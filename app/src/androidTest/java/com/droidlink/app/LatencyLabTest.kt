package com.droidlink.app

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two real WebRTC peers in one process, so one clock times everything. tools/latency-lab.sh shapes the
 * loopback interface to imitate Wi-Fi. Skipped unless that script passes `lab`. Software VP8 and synthetic
 * pictures: this measures how packets are sent and queued, not capture, hardware codecs or a display.
 */
@RunWith(AndroidJUnit4::class)
class LatencyLabTest {
    private val args = InstrumentationRegistry.getArguments()
    private val lab get() = args.getString("lab")
    private val voiceOn get() = args.getString("voice") == "on"
    private fun cpuPercent(sinceCpu: Long, sinceMs: Long) = (android.os.Process.getElapsedCpuTime() - sinceCpu) * 100.0 / (SystemClock.elapsedRealtime() - sinceMs)
    private val seconds get() = args.getString("seconds")?.toInt() ?: 30

    private class Link(trials: String) {
        val factory: PeerConnectionFactory
        val host: PeerConnection
        val joiner: PeerConnection
        @Volatile var onTrack: (VideoTrack) -> Unit = {}
        @Volatile var onChannel: (DataChannel) -> Unit = {}
        private val early = List(2) { mutableListOf<IceCandidate>() }
        private var ready = false
        /** Every port the joiner can receive on. The connection may move between them. */
        val joinerPorts: MutableSet<String> = java.util.Collections.synchronizedSet(sortedSetOf())
        private val connected = CountDownLatch(2)

        init {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions
                .builder(InstrumentationRegistry.getInstrumentation().targetContext).setFieldTrials(trials).createInitializationOptions())
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(SoftwareVideoEncoderFactory()).setVideoDecoderFactory(SoftwareVideoDecoderFactory())
                .createPeerConnectionFactory()
            val peers = arrayOfNulls<PeerConnection>(2)
            fun observer(side: Int) = object : PeerConnection.Observer {
                override fun onIceCandidate(c: IceCandidate) {
                    if (side == 1 && " udp " in c.sdp) joinerPorts += c.sdp.split(' ')[5]
                    val now = synchronized(early) { if (ready) true else { early[1 - side].add(c); false } }
                    if (now) peers[1 - side]!!.addIceCandidate(c)
                }
                override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
                    if (s == PeerConnection.PeerConnectionState.CONNECTED) connected.countDown()
                }
                override fun onTrack(t: RtpTransceiver) { (t.receiver.track() as? VideoTrack)?.let { onTrack(it) } }
                override fun onDataChannel(c: DataChannel) = onChannel(c)
                override fun onSignalingChange(s: PeerConnection.SignalingState) = Unit
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) = Unit
                override fun onIceConnectionReceivingChange(v: Boolean) = Unit
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) = Unit
                override fun onIceCandidatesRemoved(v: Array<out IceCandidate>) = Unit
                override fun onAddStream(s: MediaStream) = Unit
                override fun onRemoveStream(s: MediaStream) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) = Unit
            }
            for (i in 0..1) peers[i] = factory.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()), observer(i))!!
            host = peers[0]!!; joiner = peers[1]!!
        }

        fun connect() {
            val offer = describe(host, true); apply(host, offer, true); apply(joiner, offer, false)
            val answer = describe(joiner, false); apply(joiner, answer, true); apply(host, answer, false)
            val held = synchronized(early) { ready = true; early.map { it.toList() } }
            held[0].forEach { host.addIceCandidate(it) }; held[1].forEach { joiner.addIceCandidate(it) }
            assertTrue("Local connection failed", connected.await(20, TimeUnit.SECONDS))
        }

        private fun describe(peer: PeerConnection, offer: Boolean): SessionDescription {
            val done = CountDownLatch(1); var out: SessionDescription? = null
            val o = object : SdpObserver {
                override fun onCreateSuccess(v: SessionDescription) { out = v; done.countDown() }
                override fun onCreateFailure(e: String) { done.countDown() }
                override fun onSetSuccess() = Unit
                override fun onSetFailure(e: String) = Unit
            }
            if (offer) peer.createOffer(o, MediaConstraints()) else peer.createAnswer(o, MediaConstraints())
            assertTrue(done.await(10, TimeUnit.SECONDS)); return requireNotNull(out)
        }

        private fun apply(peer: PeerConnection, d: SessionDescription, local: Boolean) {
            val done = CountDownLatch(1); var error: String? = null
            val o = object : SdpObserver {
                override fun onSetSuccess() { done.countDown() }
                override fun onSetFailure(e: String) { error = e; done.countDown() }
                override fun onCreateSuccess(v: SessionDescription) = Unit
                override fun onCreateFailure(e: String) = Unit
            }
            if (local) peer.setLocalDescription(o, d) else peer.setRemoteDescription(o, d)
            assertTrue(done.await(10, TimeUnit.SECONDS)); assertNull(error)
        }
        fun close() { host.dispose(); joiner.dispose(); factory.dispose() }
    }

    private fun List<Double>.at(q: Double) = if (isEmpty()) Double.NaN else sorted()[((size - 1) * q).toInt()]
    private fun summary(v: List<Double>) = "n=%d p50=%.1f p95=%.1f p99=%.1f max=%.1f".format(v.size, v.at(.5), v.at(.95), v.at(.99), v.maxOrNull() ?: Double.NaN)

    /** Time from handing a picture to WebRTC until the same picture comes out on the other side. */
    @Test fun video() {
        assumeTrue(lab == "video")
        val guardOn = args.getString("guard") == "on"
        val trials = StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS
        val link = Link(trials)
        val width = 640; val height = 360; val fps = 30
        val sentAt = LongArray(4096)
        val delays = CopyOnWriteArrayList<Double>()
        val received = AtomicInteger()
        val measuring = java.util.concurrent.atomic.AtomicBoolean()
        val worker = HandlerThread("LabStats").apply { start() }
        val source = link.factory.createVideoSource(true)
        val track = link.factory.createVideoTrack("lab", source)
        try {
            link.onTrack = { remote -> remote.addSink { frame ->
                val now = SystemClock.elapsedRealtimeNanos()
                val i420 = frame.buffer.toI420()!!
                // Twelve blocks along the top edge carry the picture number.
                var id = 0
                for (bit in 0 until 12) if ((i420.dataY.get(16 * i420.strideY + bit * 48 + 24).toInt() and 255) > 127) id = id or (1 shl bit)
                i420.release()
                val at = sentAt[id]
                if (at != 0L && measuring.get()) { delays += (now - at) / 1e6; received.incrementAndGet() }
            } }
            val sender = link.host.addTrack(track, listOf("lab"))
            val ceiling = VideoQualityPolicy.autoTarget(60, 0).maxBitrateBps
            fun limit(bps: Int) { val p = sender.parameters; p.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
                p.encodings.forEach { it.minBitrateBps = 150_000; it.maxBitrateBps = bps; it.maxFramerate = fps }; sender.parameters = p }
            limit(ceiling)
            link.connect(); limit(ceiling)
            link.host.setBitrate(150_000, 3_500_000, ceiling)
            // The script now sends everything addressed to the joiner through the weak link.
            val voice = if (voiceOn) VoicePair().also { it.bitrate(16_000) } else null // the app lowers voice on a weak connection
            Log.i("LatencyLab", "LAB_PORT ${(link.joinerPorts + voice?.joiner?.ports.orEmpty()).joinToString(" ")}")
            SystemClock.sleep(6_000)
            val guard = HostLinkGuard()
            val rtts = CopyOnWriteArrayList<Double>(); val rates = CopyOnWriteArrayList<Double>(); val caps = CopyOnWriteArrayList<String>()
            val handler = Handler(worker.looper)
            var bytes = 0L; var bytesAt = 0L
            fun poll() { link.host.getStats { report -> handler.post {
                val now = SystemClock.elapsedRealtime()
                val s = HostLinkSample.from(report)
                val rate = if (bytesAt == 0L) null else VideoStatsPolicy.bitrateBps(s.bytesSent, bytes, now - bytesAt)
                bytes = s.bytesSent; bytesAt = now
                if (measuring.get()) { s.rttMs?.let { rtts += it }; rate?.let { rates += it / 1e6 } }
                if (guardOn && guard.observe(now, s.rttMs, rate, ceiling)) { limit(guard.capBps ?: ceiling); caps += "%.1f".format((guard.capBps ?: ceiling) / 1e6) }
            } } }
            val noise = java.util.Random(7)
            // Moving detail that needs a lot of bandwidth, like a fast game. Reused so the emulator keeps up.
            val pictures = List(12) { JavaI420Buffer.allocate(width, height).also { b ->
                val row = ByteArray(width)
                val luma = b.dataY // Each call returns a new view with its own position.
                for (y in 0 until height) { for (x in 0 until width) row[x] = (64 + noise.nextInt(120)).toByte(); luma.position(y * b.strideY); luma.put(row) }
                for (c in 0 until b.dataU.capacity()) { b.dataU.put(c, 128.toByte()); b.dataV.put(c, 128.toByte()) }
            } }
            val total = (seconds + 8) * fps
            val cpu = android.os.Process.getElapsedCpuTime(); val cpuAt = SystemClock.elapsedRealtime()
            val start = SystemClock.elapsedRealtimeNanos()
            for (n in 0 until total) {
                val wait = start + n * 1_000_000_000L / fps - SystemClock.elapsedRealtimeNanos()
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait)
                if (n == 8 * fps) measuring.set(true)
                if (n % (fps * HostLinkGuard.SAMPLE_MS / 1_000).toInt() == 0) poll()
                val id = n % 4095 + 1
                val b = pictures[n % pictures.size]
                for (bit in 0 until 12) { val v = if (id shr bit and 1 == 1) 235.toByte() else 16.toByte()
                    for (y in 0 until 32) for (x in 0 until 48) b.dataY.put(y * b.strideY + bit * 48 + x, v) }
                b.retain()
                val now = SystemClock.elapsedRealtimeNanos()
                sentAt[id] = now
                val frame = VideoFrame(b, 0, now)
                source.capturerObserver.onFrameCaptured(frame); frame.release()
            }
            SystemClock.sleep(1_500)
            pictures.forEach { it.release() }
            val cpuUsed = cpuPercent(cpu, cpuAt); voice?.close()
            Log.i("LatencyLab", "LAB_RESULT video ${args.getString("name")} guard=$guardOn voice=$voiceOn cpuPercent=${cpuUsed.toInt()} delayMs[${summary(delays)}] shownFps=%.1f mbps=%.2f rttMs[${summary(rtts)}] caps=${caps.joinToString("/")}"
                .format(received.get().toDouble() / seconds, rates.average()))
            assertTrue("No pictures arrived", received.get() > 30)
            assertTrue("The picture was too simple to load the link", rates.average() > .5)
        } finally { worker.quitSafely(); link.close() }
    }

    /** Time from sending a button until the host receives it, on the app's two channels with still sticks. */
    @Test fun buttons() {
        assumeTrue(lab == "buttons")
        val probeOn = args.getString("probe") == "on"
        val link = Link(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS)
        val sent = ConcurrentHashMap<Int, Long>(); val delays = CopyOnWriteArrayList<Double>()
        val app = HandlerThread("LabApp").apply { start() }
        val handler = Handler(app.looper)
        try {
            link.onChannel = { c -> c.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(p: Long) = Unit
                override fun onStateChange() = Unit
                override fun onMessage(m: DataChannel.Buffer) {
                    val now = SystemClock.elapsedRealtimeNanos()
                    val b = ByteArray(m.data.remaining()); m.data.get(b)
                    val t = String(b)
                    if (t.startsWith("KEY|")) sent[t.substringAfter('|').toInt()]?.let { delays += (now - it) / 1e6; if (now - it > 400_000_000L) Log.i("LatencyLab", "SLOW $t ms=${(now - it) / 1_000_000}") }
                }
            }) }
            // The host creates both channels in the app; the joiner sends on them.
            val keys = link.joiner.createDataChannel("droidlink-controls", DataChannel.Init().apply { ordered = true })
            val axes = link.joiner.createDataChannel("droidlink-axes", DataChannel.Init().apply { ordered = false; maxRetransmits = 0 })
            // An offer from the host needs a data section, so it opens one of its own.
            link.host.createDataChannel("lab", DataChannel.Init())
            link.connect()
            val end = SystemClock.elapsedRealtime() + 15_000
            while (keys.state() != DataChannel.State.OPEN || axes.state() != DataChannel.State.OPEN) { check(SystemClock.elapsedRealtime() < end); SystemClock.sleep(20) }
            fun send(c: DataChannel, s: String) = c.send(DataChannel.Buffer(ByteBuffer.wrap(s.toByteArray()), false))
            val sticks = "AXIS|012345|device-1|2|1|100000|0|20|0.0|0.0|0.0|0.0|0.0|0.0|0.0|0.0"
            val heartbeat = AnalogStateHeartbeat(ControllerTransportPolicy.ANALOG_HEARTBEAT_MS, SystemClock::uptimeMillis,
                { r, d -> handler.postDelayed(r, d) }, handler::removeCallbacks) { _, _ -> send(axes, sticks) }
            val probe = ButtonLossProbe({ r, d -> handler.postDelayed(r, d) }, handler::removeCallbacks) { send(axes, sticks); heartbeat.transmitted() }
            handler.post { heartbeat.ensureStarted(FloatArray(8)) }
            // Tells a stall of the test machine apart from a stall of the connection.
            val worstPause = AtomicInteger(); val ticking = java.util.concurrent.atomic.AtomicBoolean(true)
            val ticker = Thread { var last = SystemClock.elapsedRealtime(); while (ticking.get()) { SystemClock.sleep(10); val t = SystemClock.elapsedRealtime()
                worstPause.accumulateAndGet((t - last).toInt(), ::maxOf); last = t } }.apply { start() }
            val random = java.util.Random(args.getString("seed")?.toLong() ?: 11L)
            val presses = seconds * 6
            val voice = if (voiceOn) VoicePair() else null
            val cpu = android.os.Process.getElapsedCpuTime(); val cpuAt = SystemClock.elapsedRealtime()
            for (n in 1..presses) {
                handler.post { sent[n] = SystemClock.elapsedRealtimeNanos(); send(keys, "KEY|$n"); if (probeOn) probe.buttonSent() }
                SystemClock.sleep(90L + random.nextInt(150))
            }
            SystemClock.sleep(3_000)
            handler.post { heartbeat.stop(); probe.stop() }
            ticking.set(false); ticker.join()
            val cpuUsed = cpuPercent(cpu, cpuAt); voice?.close()
            Log.i("LatencyLab", "LAB_RESULT buttons ${args.getString("name")} probe=$probeOn voice=$voiceOn cpuPercent=${cpuUsed.toInt()} delayMs[${summary(delays)}] over100ms=${delays.count { it > 100 }} lostForever=${presses - delays.size} machinePauseMs=$worstPause")
            assertEquals("Every press must arrive", presses, delays.size)
        } finally { app.quitSafely(); link.close() }
    }
}
