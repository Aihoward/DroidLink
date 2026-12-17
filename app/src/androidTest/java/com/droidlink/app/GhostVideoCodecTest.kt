package com.droidlink.app

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Pinned WebRTC hardware codecs, synthetic I420 -> H264 -> I420. No network or display. */
@RunWith(AndroidJUnit4::class)
class GhostVideoCodecTest {
    @Test fun compareAdvertisedH264ProfilesAt720p() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
            .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS).createInitializationOptions())
        val factory = HardwareVideoEncoderFactory(null, true, true)
        val profiles = factory.supportedCodecs.filter { it.name.equals("H264", true) }
        assertTrue("No hardware H264 profile", profiles.isNotEmpty())
        // Paired order reversal limits simple warm-up/order bias. No default is changed by this test.
        for (round in 0..1) {
            for (codec in if (round == 0) profiles else profiles.reversed()) {
                for (surface in if (round == 0) listOf(false, true) else listOf(true, false)) {
                    runCodec(factory, codec, round, surface)
                }
            }
        }
    }

    private fun runCodec(factory: HardwareVideoEncoderFactory, codec: VideoCodecInfo, round: Int, surface: Boolean) {
        val width = 1280
        val height = 720
        val total = 150
        val warmup = 30
        val worker = HandlerThread("GhostCodecDecode").apply { start() }
        val handler = Handler(worker.looper)
        val encoder = factory.createEncoder(codec) ?: error("Advertised encoder unavailable")
        val egl = if (surface) EglBase.create() else null
        val decoder = HardwareVideoDecoderFactory(egl?.eglBaseContext).createDecoder(codec) ?: error("No matching hardware decoder")
        val encodeTimes = LatencyWindow(total)
        val decodeTimes = LatencyWindow(total)
        val combinedTimes = LatencyWindow(total)
        val captureStarts = ConcurrentHashMap<Long, Long>()
        val decodeStarts = ConcurrentHashMap<Long, Long>()
        val sequence = ConcurrentHashMap<Long, Int>()
        val frameCompletions = ConcurrentHashMap<Long, CountDownLatch>()
        val decoded = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val initialized = CountDownLatch(1)
        val complete = CountDownLatch(1)
        var encoderInitialized = false
        val buffer = JavaI420Buffer.allocate(width, height)
        // Fixed synthetic chroma; update the luma pattern each frame. Not representative game content.
        for (i in 0 until buffer.dataU.capacity()) buffer.dataU.put(i, 128.toByte())
        for (i in 0 until buffer.dataV.capacity()) buffer.dataV.put(i, 128.toByte())
        try {
            handler.post {
                try {
                    assertEquals(VideoCodecStatus.OK, decoder.initDecode(VideoDecoder.Settings(4, width, height)) { frame, _, _ ->
                        val now = SystemClock.elapsedRealtimeNanos()
                        val key = frame.timestampNs / 1_000_000
                        val index = sequence.remove(key)
                        val capture = captureStarts.remove(key)
                        val decode = decodeStarts.remove(key)
                        if (index != null && index >= warmup && capture != null && decode != null) {
                            decodeTimes.recordMicros((now - decode) / 1000)
                            combinedTimes.recordMicros((now - capture) / 1000)
                        }
                        if (decoded.incrementAndGet() == total) complete.countDown()
                        frameCompletions.remove(key)?.countDown()
                    })
                } catch (error: Throwable) { failure.set(error) }
                finally { initialized.countDown() }
            }
            assertTrue(initialized.await(5, TimeUnit.SECONDS))
            failure.get()?.let { throw it }
            assertEquals(VideoCodecStatus.OK, encoder.initEncode(VideoEncoder.Settings(4, width, height, 3500, 60, 1, false)) { image, _ ->
                val key = image.captureTimeNs / 1_000_000
                val now = SystemClock.elapsedRealtimeNanos()
                val start = captureStarts[key]
                if ((sequence[key] ?: -1) >= warmup && start != null) encodeTimes.recordMicros((now - start) / 1000)
                image.retain()
                handler.post {
                    try {
                        decodeStarts[key] = SystemClock.elapsedRealtimeNanos()
                        val status = decoder.decode(image, VideoDecoder.DecodeInfo(false, 0))
                        if (status != VideoCodecStatus.OK && status != VideoCodecStatus.NO_OUTPUT) error("decode=$status")
                    } catch (error: Throwable) { failure.compareAndSet(null, error) }
                    finally { image.release() }
                }
            })
            encoderInitialized = true
            var nextSubmissionNs = SystemClock.elapsedRealtimeNanos()
            var firstSubmissionNs = 0L
            var lastSubmissionNs = 0L
            repeat(total) { index ->
                // Isolate codec latency: never replay overdue frames as a burst after a pause.
                // The separate RTP/stall tests cover real-time throughput and latest-frame dropping.
                val wait = nextSubmissionNs - SystemClock.elapsedRealtimeNanos()
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait)
                val luma = buffer.dataY
                for (y in 0 until height) {
                    // Moving stripes exercise inter-frame changes without allocating per pixel.
                    val value = if ((y + index * 8) % 128 < 64) 48.toByte() else 200.toByte()
                    for (x in 0 until width) luma.put(y * buffer.strideY + x, value)
                }
                val timestamp = SystemClock.elapsedRealtimeNanos()
                if (firstSubmissionNs == 0L) firstSubmissionNs = timestamp
                lastSubmissionNs = timestamp
                nextSubmissionNs = timestamp + 16_666_667L
                val key = timestamp / 1_000_000
                val frameComplete = CountDownLatch(1)
                frameCompletions[key] = frameComplete
                sequence[key] = index
                captureStarts[key] = timestamp
                buffer.retain()
                val frame = VideoFrame(buffer, 0, timestamp)
                try {
                    val type = if (index == 0) EncodedImage.FrameType.VideoFrameKey else EncodedImage.FrameType.VideoFrameDelta
                    assertEquals(VideoCodecStatus.OK, encoder.encode(frame, VideoEncoder.EncodeInfo(arrayOf(type))))
                } finally { frame.release() }
                assertTrue("Codec did not finish input frame $index", frameComplete.await(2, TimeUnit.SECONDS))
                failure.get()?.let { throw it }
            }
            assertTrue("Missing codec output: ${decoded.get()}/$total", complete.await(10, TimeUnit.SECONDS))
            failure.get()?.let { throw it }
            assertTrue("No post-warmup timings matched", combinedTimes.snapshotJson().contains("\"samples\":120"))
            val submittedFps = (total - 1) * 1_000_000_000.0 / (lastSubmissionNs - firstSubmissionNs)
            Log.i("GhostVideoTest", "CODEC_RESULT round=$round surfaceOutput=$surface profile=${codec.params["profile-level-id"]} encoder=${encoder.implementationName} decoder=${decoder.implementationName} frames=${decoded.get()} size=1280x720 requestedFps=60 inputPacing=single-inflight-no-catchup submittedFps=$submittedFps bitrate=3500000 warmup=$warmup encodeUs=${encodeTimes.snapshotJson()} decodeUs=${decodeTimes.snapshotJson()} combinedUs=${combinedTimes.snapshotJson()} scope=synthetic-I420-codec-callbacks excludes=capture+network+jitter+render+display")
        } finally {
            if (encoderInitialized) encoder.release()
            val released = CountDownLatch(1)
            handler.post { try { decoder.release() } finally { released.countDown() } }
            released.await(5, TimeUnit.SECONDS)
            worker.quitSafely()
            worker.join(5000)
            buffer.release()
            egl?.release()
        }
    }
}
