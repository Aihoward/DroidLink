package com.droidlink.app

import android.opengl.GLES20
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class GhostBufferingTest {
    private fun initialize() {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(
            InstrumentationRegistry.getInstrumentation().targetContext)
            .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS).createInitializationOptions())
    }

    @Test fun captureForwardsBeforeDiagnosticsAndSurvivesTelemetryFailure() {
        initialize()
        val order = mutableListOf<String>()
        val frame = VideoFrame(JavaI420Buffer.allocate(16, 16), 0, System.nanoTime())
        val delegate = object : CapturerObserver {
            override fun onCapturerStarted(success: Boolean) { order += "start" }
            override fun onCapturerStopped() { order += "stop" }
            override fun onFrameCaptured(value: VideoFrame) { assertSame(frame, value); order += "frame" }
        }
        val observer = ForwardFirstCapturerObserver(delegate, {
            order += "diagnostics"
            throw IllegalStateException("synthetic telemetry failure")
        }, { order += "diagnosticFailure" })
        try {
            observer.onCapturerStarted(true)
            repeat(2) { observer.onFrameCaptured(frame) }
            observer.onCapturerStopped()
            assertEquals(listOf("start", "frame", "diagnostics", "diagnosticFailure",
                "frame", "diagnostics", "diagnosticFailure", "stop"), order)
            assertTrue(observer.forwardDurations.snapshotJson().contains("\"samples\":1"))
        } finally { frame.release() }
    }

    @Test fun surfaceCaptureRecoversAfterHeldTextureWithoutRetainingAllFrames() {
        initialize()
        val root = EglBase.create()
        val helper = SurfaceTextureHelper.create("GhostSyntheticCapture", root.eglBaseContext)
        helper.setTextureSize(320, 180)
        val surface = Surface(helper.surfaceTexture)
        val producer = EglBase.create(root.eglBaseContext, EglBase.CONFIG_RECORDABLE)
        val held = AtomicReference<VideoFrame?>()
        val received = AtomicInteger()
        val latest = AtomicLong()
        val first = CountDownLatch(1)
        val recovered = CountDownLatch(1)
        val callbackTimes = LatencyWindow(60)
        val finalTimestamp = AtomicLong(Long.MAX_VALUE)
        helper.startListening { frame ->
            latest.set(frame.timestampNs)
            val age = System.nanoTime() - frame.timestampNs
            if (age >= 0) callbackTimes.recordMicros(age / 1000)
            if (received.incrementAndGet() == 1) {
                frame.retain(); held.set(frame); first.countDown()
            }
            if (frame.timestampNs >= finalTimestamp.get()) recovered.countDown()
        }
        try {
            producer.createSurface(surface); producer.makeCurrent()
            fun produce(index: Int): Long {
                GLES20.glClearColor(index / 30f, .2f, .4f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                val timestamp = System.nanoTime()
                producer.swapBuffers(timestamp)
                return timestamp
            }
            produce(0)
            assertTrue(first.await(3, TimeUnit.SECONDS))
            // Release on helper thread even if the producer experiences BufferQueue backpressure.
            helper.handler.postDelayed({ held.getAndSet(null)?.release() }, 120)
            for (i in 1..30) {
                if (i == 30) finalTimestamp.set(System.nanoTime())
                produce(i)
                SystemClock.sleep(4)
            }
            assertTrue("Capture failed to recover after held texture", recovered.await(3, TimeUnit.SECONDS))
            assertTrue("Expected coalescing while texture was retained", received.get() < 31)
            Log.i("GhostBufferTest", "CAPTURE_SURFACE produced=31 delivered=${received.get()} heldTextureMs=120 latestReached=true callbackAgeUs=${callbackTimes.snapshotJson()} scope=synthetic-EGL-to-SurfaceTexture excludes=MediaProjection+encode+network+display")
        } finally {
            held.getAndSet(null)?.release()
            helper.stopListening()
            producer.release(); surface.release(); helper.dispose(); root.release()
        }
    }

    @Test fun localPeerConnectionProcessesVideoAndReportsJitterBuffer() {
        initialize()
        val egl = EglBase.create()
        val factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        val peers = arrayOfNulls<PeerConnection>(2)
        val queued = arrayOf(mutableListOf<IceCandidate>(), mutableListOf())
        var ready = false
        val received = AtomicInteger()
        val connection = CountDownLatch(1)
        val error = AtomicReference<String?>()
        fun observer(side: Int) = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                val target = synchronized(queued) {
                    if (ready) peers[1 - side] else { queued[1 - side].add(candidate); null }
                }
                target?.addIceCandidate(candidate)
            }
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                if (side == 1 && (state == PeerConnection.IceConnectionState.CONNECTED || state == PeerConnection.IceConnectionState.COMPLETED)) connection.countDown()
            }
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                (receiver.track() as? VideoTrack)?.addSink { received.incrementAndGet() }
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionReceivingChange(value: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(values: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
        }
        val source = factory.createVideoSource(true)
        val track = factory.createVideoTrack("synthetic-capture", source)
        try {
            for (i in 0..1) peers[i] = factory.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()), observer(i))!!
            val sender = peers[0]!!.addTrack(track, listOf("ghost-video-only"))!!
            val parameters = sender.parameters
            parameters.encodings.forEach { it.maxFramerate = 60; it.maxBitrateBps = 3_500_000 }
            assertTrue(sender.setParameters(parameters))
            val codecs = factory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs
            val transceiver = peers[0]!!.transceivers.first()
            transceiver.setCodecPreferences(codecs.sortedBy { if (it.name.equals("H264", true)) 0 else 1 })
            val offer = description(peers[0]!!, true)
            setDescription(peers[0]!!, offer, true); setDescription(peers[1]!!, offer, false)
            val answer = description(peers[1]!!, false)
            setDescription(peers[1]!!, answer, true); setDescription(peers[0]!!, answer, false)
            val pending = synchronized(queued) { ready = true; queued.map { it.toList() } }
            for (i in 0..1) pending[i].forEach { peers[i]!!.addIceCandidate(it) }
            assertTrue("Local ICE failed", connection.await(10, TimeUnit.SECONDS))
            source.adaptOutputFormat(640, 360, 60)
            source.capturerObserver.onCapturerStarted(true)
            val start = SystemClock.uptimeMillis()
            repeat(360) { index ->
                val wait = start + index * 1000L / 120 - SystemClock.uptimeMillis()
                if (wait > 0) SystemClock.sleep(wait)
                val buffer = JavaI420Buffer.allocate(640, 360)
                buffer.dataY.apply { while (hasRemaining()) put(if (index % 2 == 0) 80.toByte() else 160.toByte()) }
                buffer.dataU.apply { while (hasRemaining()) put(128.toByte()) }
                buffer.dataV.apply { while (hasRemaining()) put(128.toByte()) }
                val frame = VideoFrame(buffer, 0, System.nanoTime())
                try { source.capturerObserver.onFrameCaptured(frame) } finally { frame.release() }
            }
            SystemClock.sleep(500)
            val done = CountDownLatch(1)
            peers[1]!!.getStats { report ->
                val video = report.statsMap.values.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "video" }
                if (video == null) error.set("No inbound video stats") else {
                    fun number(key: String) = (video.members[key] as? Number)?.toDouble()
                    val emitted = number("jitterBufferEmittedCount")
                    val jitterMs = if (emitted != null && emitted > 0) number("jitterBufferDelay")?.times(1000)?.div(emitted) else null
                    Log.i("GhostBufferTest", "LOCAL_RTP offered=360 inputRequestedHz=120 adaptedTargetHz=60 decodedSinkFrames=${received.get()} framesDecoded=${number("framesDecoded")} dropped=${number("framesDropped")} jitterBufferIntervalMeanMs=$jitterMs scope=single-device-local-ICE excludes=MediaProjection+internet+display")
                }
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS)); assertNull(error.get())
            assertTrue("Video did not traverse local RTP pipeline", received.get() > 30)
        } finally {
            peers.forEach { it?.dispose() }
            track.dispose(); source.dispose(); factory.dispose(); egl.release()
        }
    }

    @Test fun debugLocalStreamingHelperReportsHardwarePipelineWithoutCaptureConsent() {
        initialize()
        val egl = EglBase.create()
        val factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        val source = factory.createVideoSource(true)
        val track = factory.createVideoTrack("ghost-helper-smoke", source)
        val loop = LocalVideoLoopback(factory)
        var stopped = false
        try {
            loop.start(track)
            source.adaptOutputFormat(640, 360, 60)
            source.capturerObserver.onCapturerStarted(true)
            repeat(120) { index ->
                val buffer = JavaI420Buffer.allocate(640, 360)
                buffer.dataY.apply { while (hasRemaining()) put(if (index % 2 == 0) 80.toByte() else 160.toByte()) }
                buffer.dataU.apply { while (hasRemaining()) put(128.toByte()) }
                buffer.dataV.apply { while (hasRemaining()) put(128.toByte()) }
                val frame = VideoFrame(buffer, 0, System.nanoTime())
                try { source.capturerObserver.onFrameCaptured(frame) } finally { frame.release() }
                SystemClock.sleep(17)
            }
            SystemClock.sleep(300)
            val report = loop.stopAndReport(2400)
            stopped = true
            assertTrue(report.getInt("decodedSinkFrames") > 30)
            val sample = report.getJSONArray("samples").getJSONObject(0)
            assertTrue(sample.getJSONObject("sender").getDouble("framesEncoded") > 30)
            assertTrue(sample.getJSONObject("receiver").getDouble("framesDecoded") > 30)
            assertEquals("video/H264", sample.getJSONObject("receiver").getString("mimeType"))
        } finally {
            if (!stopped) loop.stopAndReport(0)
            track.dispose(); source.dispose(); factory.dispose(); egl.release()
        }
    }

    private fun description(peer: PeerConnection, offer: Boolean): SessionDescription {
        val done = CountDownLatch(1)
        var result: SessionDescription? = null
        val observer = object : SdpObserver {
            override fun onCreateSuccess(value: SessionDescription) { result = value; done.countDown() }
            override fun onCreateFailure(error: String) { done.countDown() }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String) = Unit
        }
        if (offer) peer.createOffer(observer, MediaConstraints()) else peer.createAnswer(observer, MediaConstraints())
        assertTrue(done.await(5, TimeUnit.SECONDS)); return requireNotNull(result)
    }

    private fun setDescription(peer: PeerConnection, value: SessionDescription, local: Boolean) {
        val done = CountDownLatch(1)
        var failure: String? = null
        val observer = object : SdpObserver {
            override fun onSetSuccess() { done.countDown() }
            override fun onSetFailure(error: String) { failure = error; done.countDown() }
            override fun onCreateSuccess(value: SessionDescription) = Unit
            override fun onCreateFailure(error: String) = Unit
        }
        if (local) peer.setLocalDescription(observer, value) else peer.setRemoteDescription(observer, value)
        assertTrue(done.await(5, TimeUnit.SECONDS)); assertNull(failure)
    }
}
