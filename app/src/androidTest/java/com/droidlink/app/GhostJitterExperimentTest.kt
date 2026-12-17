package com.droidlink.app

import android.opengl.GLES20
import android.os.SystemClock
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Run each mode in a FRESH instrumentation process: field trials are process-global. */
@RunWith(AndroidJUnit4::class)
class GhostJitterExperimentTest {
    @Test fun measureSyntheticTextureStreamingWithOneSourcePause() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val mode = InstrumentationRegistry.getArguments().getString("ghostJitterMode") ?: "baseline"
        val trial = InstrumentationRegistry.getArguments().getString("ghostJitterTrial") ?: "0"
        require(trial.matches(Regex("[0-9]{1,3}")))
        val trials = when (mode) {
            "baseline" -> StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS
            "senderstart" -> StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS
            "unpaced" -> StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS.replace("min_pacing:4ms", "min_pacing:0ms")
            "zero" -> StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS.replace("max_ms:60", "max_ms:0").replace("min_pacing:4ms", "min_pacing:0ms")
            else -> error("Unknown experiment")
        }
        val context = instrumentation.targetContext
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
            .setFieldTrials(trials).createInitializationOptions())
        val egl = EglBase.create()
        val factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        val source = factory.createVideoSource(true)
        source.adaptOutputFormat(1280, 720, 60)
        val track = factory.createVideoTrack("ghost-jitter-texture", source)
        val loop = LocalVideoLoopback(factory, if (mode == "senderstart") 2_500_000 else null)
        val helper = SurfaceTextureHelper.create("GhostJitterSurface", egl.eglBaseContext)
        helper.setTextureSize(1280, 720)
        val surface = Surface(helper.surfaceTexture)
        val producer = EglBase.create(egl.eglBaseContext, EglBase.CONFIG_RECORDABLE)
        val captured = AtomicInteger()
        helper.startListening { frame -> source.capturerObserver.onFrameCaptured(frame); captured.incrementAndGet() }
        var stopped = false
        try {
            loop.start(track)
            producer.createSurface(surface); producer.makeCurrent()
            source.capturerObserver.onCapturerStarted(true)
            val start = SystemClock.uptimeMillis()
            var decodedBeforePause = 0
            repeat(960) { index ->
                // 120Hz source for eight seconds, with a single 120ms source pause at four seconds.
                val due = start + index * 1000L / 120 + if (index >= 480) 120 else 0
                val wait = due - SystemClock.uptimeMillis()
                if (wait > 0) SystemClock.sleep(wait)
                if (index == 479) decodedBeforePause = loop.decoded.get()
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
                GLES20.glClearColor(.05f, .08f, .12f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                GLES20.glScissor((index * 5) % 1180, 200, 100, 300)
                GLES20.glClearColor(0f, 1f, 1f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                producer.swapBuffers(System.nanoTime())
                if (index == 450) loop.sample(SystemClock.uptimeMillis() - start)
            }
            SystemClock.sleep(300)
            helper.stopListening()
            val elapsed = SystemClock.uptimeMillis() - start
            val report = loop.stopAndReport(elapsed)
            stopped = true
            report.put("experiment", mode); report.put("trial", trial); report.put("fieldTrials", trials)
            report.put("capturedTextureCallbacks", captured.get()); report.put("generatedSurfaceFrames", 960)
            report.put("elapsedMs", elapsed); report.put("sourcePauseMs", 120)
            report.put("decodedBeforePause", decodedBeforePause)
            report.put("decodedAfterPauseSnapshot", loop.decoded.get())
            report.put("note", "synthetic EGL texture input; source pause is NOT simulated packet loss or network jitter")
            File(context.filesDir, "ghost-jitter-$mode-$trial.json").writeText(report.toString(2))
            assertTrue("No recovery after source pause", loop.decoded.get() > decodedBeforePause + 150)
            assertTrue("Insufficient decoded output", report.getInt("decodedSinkFrames") > 350)
        } finally {
            helper.stopListening()
            if (!stopped) loop.stopAndReport(0)
            producer.release(); surface.release(); helper.dispose()
            track.dispose(); source.dispose(); factory.dispose(); egl.release()
        }
    }
}
