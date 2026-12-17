package com.droidlink.app

import android.app.Activity
import android.graphics.Color
import android.opengl.GLES20
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import android.os.Debug
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import org.webrtc.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import java.nio.ByteBuffer

/** Visible synthetic texture rendering only. Never requests screen capture or saves pixels. */
class RenderProbeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var renderer: SurfaceViewRenderer
    private lateinit var label: TextView
    private var root: EglBase? = null
    private var preference: ScopedClientDisplayPreference? = null
    private var previousModeId = 0
    private var streamSeconds = 30
    private var thermalStart = 0
    private val surfaceReady = CountDownLatch(1)
    private val finished = CountDownLatch(1)
    private val cadence = LatencyWindow(2048)
    private var previousVsyncNs = 0L
    private var ticking = false
    private val vsync = object : Choreographer.FrameCallback {
        override fun doFrame(time: Long) {
            if (!ticking) return
            if (previousVsyncNs != 0L) cadence.recordMicros((time - previousVsyncNs) / 1000)
            previousVsyncNs = time
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val mode = intent.getStringExtra("mode") ?: "default"
        val trial = intent.getIntExtra("trial", 0)
        streamSeconds = intent.getIntExtra("durationSeconds", 30).coerceIn(30, 600)
        thermalStart = getSystemService(PowerManager::class.java).currentThermalStatus
        require(mode in listOf("default", "60", "120", "policy", "stream", "burst")); require(trial in 0..99)
        previousModeId = window.attributes.preferredDisplayModeId
        val requested = mode.toFloatOrNull()
        val chosen = requested?.let { rate -> display!!.supportedModes.firstOrNull {
            kotlin.math.abs(it.refreshRate - rate) < 1f &&
                it.physicalWidth == display!!.mode.physicalWidth && it.physicalHeight == display!!.mode.physicalHeight
        } }
        if (chosen != null) window.attributes = window.attributes.apply { preferredDisplayModeId = chosen.modeId }
        if (mode == "policy" || mode == "stream" || mode == "burst") {
            preference = ScopedClientDisplayPreference(window, display)
            preference!!.request("Low Latency")
        }
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(applicationContext)
            .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS).createInitializationOptions())
        root = EglBase.create()
        renderer = SurfaceViewRenderer(this).apply {
            init(root!!.eglBaseContext, null)
            setEnableHardwareScaler(true); disableFpsReduction()
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setMirror(false)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) { surfaceReady.countDown() }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
            })
        }
        label = TextView(this).apply { text = "Ghost renderer test: $mode. No screen recording."; setTextColor(Color.WHITE); setBackgroundColor(Color.BLACK) }
        setContentView(FrameLayout(this).apply {
            addView(renderer, FrameLayout.LayoutParams(-1, -1))
            addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48))
        })
        File(filesDir, "ghost-render-stage.txt").writeText("running-$mode-$trial")
        ticking = true
        Choreographer.getInstance().postFrameCallback(vsync)
        worker.execute { runProbe(mode, trial, chosen != null) }
    }

    private fun runProbe(mode: String, trial: Int, supported: Boolean) {
        if (mode == "stream") { runStreamingProbe(trial); return }
        if (mode == "burst") { runBurstProbe(trial); return }
        var helper: SurfaceTextureHelper? = null
        var surface: Surface? = null
        var producer: EglBase? = null
        val renderTimes = LatencyWindow(512)
        val sourceTimes = LatencyWindow(512)
        val waiting = AtomicReference<CountDownLatch?>()
        val frameIndex = AtomicInteger()
        var submitted = 0
        var completed = 0
        var failure: String? = null
        val started = SystemClock.uptimeMillis()
        try {
            check(surfaceReady.await(5, TimeUnit.SECONDS)) { "Renderer surface timeout" }
            // Let any scoped display-mode transition settle before collecting timed frames.
            SystemClock.sleep(1000)
            helper = SurfaceTextureHelper.create("GhostRenderSource", root!!.eglBaseContext)
            helper.setTextureSize(1280, 720)
            surface = Surface(helper.surfaceTexture)
            producer = EglBase.create(root!!.eglBaseContext, EglBase.CONFIG_RECORDABLE)
            producer.createSurface(surface); producer.makeCurrent()
            helper.startListening { frame ->
                val begin = System.nanoTime()
                if (frameIndex.get() >= 30) sourceTimes.recordMicros((begin - frame.timestampNs).coerceAtLeast(0L) / 1000)
                // One submitted frame at a time: scale-zero listener maps unambiguously to this frame.
                // Pinned default renderer executes this callback after synchronous eglSwapBuffers.
                renderer.addFrameListener({
                    if (frameIndex.get() >= 30) renderTimes.recordMicros((System.nanoTime() - begin) / 1000)
                    waiting.get()?.countDown()
                }, 0f)
                renderer.onFrame(frame)
            }
            val origin = SystemClock.uptimeMillis()
            repeat(330) { index ->
                frameIndex.set(index)
                val delay = origin + index * 1000L / 60 - SystemClock.uptimeMillis()
                if (delay > 0) SystemClock.sleep(delay)
                val done = CountDownLatch(1); waiting.set(done)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
                GLES20.glClearColor(.05f, .1f, .15f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST); GLES20.glScissor(index * 7 % 1180, 150, 100, 400)
                GLES20.glClearColor(0f, 1f, 1f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                producer.swapBuffers(System.nanoTime()); submitted++
                check(done.await(2, TimeUnit.SECONDS)) { "Renderer callback timeout" }; completed++
            }
        } catch (error: Exception) { failure = error.javaClass.simpleName + ": " + error.message }
        finally {
            helper?.stopListening()
            producer?.release(); surface?.release(); helper?.dispose()
        }
        main.post {
            ticking = false
            Choreographer.getInstance().removeFrameCallback(vsync)
            val report = JSONObject().apply {
                put("mode", mode); put("trial", trial); put("modeSupported", mode == "default" || supported || (mode == "policy" && window.attributes.preferredDisplayModeId > 0))
                put("recordedAtEpochMs", System.currentTimeMillis())
                put("reportedRefreshRateHz", display?.refreshRate)
                put("reportedModeRateHz", display?.mode?.refreshRate)
                put("submittedFrames", submitted); put("completedCallbacks", completed)
                put("durationMs", SystemClock.uptimeMillis() - started)
                put("error", failure ?: JSONObject.NULL)
                put("warmupFrames", 30); put("sourceResolution", "1280x720")
                put("renderSubmitToPostSwapCallbackUs", JSONObject(renderTimes.snapshotJson()))
                put("syntheticSurfaceToRendererUs", JSONObject(sourceTimes.snapshotJson()))
                put("choreographerIntervalUs", JSONObject(cadence.snapshotJson()))
                put("scope", "serialized synthetic texture to visible SurfaceViewRenderer, post-swap callback")
                put("excludes", "capture,codec,network,physical-display-scanout,input-to-photon")
                put("requestedWindowModeId", window.attributes.preferredDisplayModeId)
                put("previousWindowModeId", previousModeId)
            }
            if (mode == "policy") {
                preference?.restore()
                report.put("restoredWindowModeId", window.attributes.preferredDisplayModeId)
            }
            File(filesDir, "ghost-render-$mode-$trial.json").writeText(report.toString(2))
            File(filesDir, "ghost-render-stage.txt").writeText("finished-$mode-$trial")
            label.text = "Rendering test finished ($mode). Numeric report saved."
            finished.countDown()
        }
    }

    override fun onDestroy() {
        ticking = false
        Choreographer.getInstance().removeFrameCallback(vsync)
        worker.shutdownNow()
        if (::renderer.isInitialized) renderer.release()
        preference?.restore()
        root?.release(); root = null
        super.onDestroy()
    }

    private fun runStreamingProbe(trial: Int) {
        var helper: SurfaceTextureHelper? = null
        var surface: Surface? = null
        var producer: EglBase? = null
        var factory: PeerConnectionFactory? = null
        var source: VideoSource? = null
        var track: VideoTrack? = null
        var loop: LocalVideoLoopback? = null
        var result: JSONObject? = null
        var error: String? = null
        val receivedSource = AtomicInteger()
        val generated = 120 * streamSeconds
        val stress = intent.getBooleanExtra("stress", false)
        val resourceSamples = org.json.JSONArray()
        val cpuStart = android.os.Process.getElapsedCpuTime()
        try {
            check(surfaceReady.await(5, TimeUnit.SECONDS))
            SystemClock.sleep(1000)
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(root!!.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(root!!.eglBaseContext)).createPeerConnectionFactory()
            source = factory.createVideoSource(true)
            source.adaptOutputFormat(1280, 720, 60)
            track = factory.createVideoTrack("ghost-render-stream", source)
            loop = LocalVideoLoopback(factory, 2_500_000, renderer)
            loop.start(track)
            helper = SurfaceTextureHelper.create("GhostRenderStreamSource", root!!.eglBaseContext)
            helper.setTextureSize(1280, 720)
            val observer = source.capturerObserver
            helper.startListening { frame -> observer.onFrameCaptured(frame); receivedSource.incrementAndGet() }
            surface = Surface(helper.surfaceTexture)
            producer = EglBase.create(root!!.eglBaseContext, EglBase.CONFIG_RECORDABLE)
            producer.createSurface(surface); producer.makeCurrent()
            observer.onCapturerStarted(true)
            val start = SystemClock.uptimeMillis()
            repeat(generated) { index ->
                val wait = start + index * 1000L / 120 - SystemClock.uptimeMillis()
                if (wait > 0) SystemClock.sleep(wait)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
                GLES20.glClearColor(.05f, .1f, .15f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST); GLES20.glScissor(index * 7 % 1180, 150, 100, 400)
                GLES20.glClearColor(0f, 1f, 1f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                if (stress && (index / 3600) % 2 == 1) {
                    repeat(24) { tile ->
                        GLES20.glScissor((tile * 53 + index * (tile + 1)) % 1216, (tile * 29 + index) % 656, 64, 64)
                        GLES20.glClearColor((index + tile) % 17 / 16f, tile % 7 / 6f, index % 11 / 10f, 1f)
                        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    }
                }
                producer.swapBuffers(System.nanoTime())
                if (index > 0 && index % 600 == 0) {
                    val elapsed = SystemClock.uptimeMillis() - start
                    loop.sample(elapsed)
                    resourceSamples.put(JSONObject().apply {
                        put("elapsedMs", elapsed)
                        put("thermalStatus", getSystemService(PowerManager::class.java).currentThermalStatus)
                        put("processCpuMs", android.os.Process.getElapsedCpuTime() - cpuStart)
                        put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize())
                        put("javaUsedBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
                        put("pssKb", Debug.getPss())
                        put("scene", if (stress && (index / 3600) % 2 == 1) "moving-tiles" else "rectangle")
                    })
                    val checkpoint = JSONObject().apply {
                        put("trial", trial); put("elapsedMs", elapsed)
                        put("plannedSourceDurationSeconds", streamSeconds)
                        put("localStreaming", loop.snapshotReport()); put("resources", resourceSamples)
                    }
                    val temporary = File(filesDir, "ghost-render-live.tmp")
                    temporary.writeText(checkpoint.toString())
                    check(temporary.renameTo(File(filesDir, "ghost-render-live.json")))
                }
            }
            helper.stopListening()
            SystemClock.sleep(500)
            result = loop.stopAndReport(SystemClock.uptimeMillis() - start)
            loop = null
        } catch (failure: Exception) { error = failure.javaClass.simpleName + ": " + failure.message }
        finally {
            helper?.stopListening()
            loop?.stopAndReport(0)
            producer?.release(); surface?.release(); helper?.dispose()
            track?.dispose(); source?.dispose(); factory?.dispose()
        }
        val streamResult = result
        main.post {
            ticking = false
            Choreographer.getInstance().removeFrameCallback(vsync)
            val report = JSONObject().apply {
                put("mode", "stream"); put("trial", trial); put("recordedAtEpochMs", System.currentTimeMillis())
                put("error", error ?: JSONObject.NULL)
                put("generatedFrames", generated); put("sourceCallbacks", receivedSource.get())
                put("plannedSourceDurationSeconds", streamSeconds)
                put("stressAlternatingScenes", stress); put("resources", resourceSamples)
                put("thermalStatusStart", thermalStart)
                put("thermalStatusEnd", getSystemService(PowerManager::class.java).currentThermalStatus)
                put("reportedRefreshRateHz", display?.refreshRate)
                put("choreographerIntervalUs", JSONObject(cadence.snapshotJson()))
                put("localStreaming", streamResult ?: JSONObject.NULL)
                put("scope", "synthetic EGL texture through local H264 RTP decode and visible SurfaceViewRenderer")
                put("excludes", "MediaProjection,remote-device,internet,physical-input-to-photon")
            }
            File(filesDir, "ghost-render-stream-$trial.json").writeText(report.toString(2))
            File(filesDir, "ghost-render-stage.txt").writeText("finished-stream-$trial")
            label.text = "Local decode-to-render test finished. Numeric report saved."
        }
    }

    private fun runBurstProbe(trial: Int) {
        val live = AtomicInteger()
        val peak = AtomicInteger()
        val stallEntered = CountDownLatch(1)
        val finishedPixel = CountDownLatch(1)
        var finalPixel = 0
        var failure: String? = null
        fun frame(luma: Int): VideoFrame {
            val width = 320; val height = 180
            val y = ByteBuffer.allocateDirect(width * height)
            val u = ByteBuffer.allocateDirect(width * height / 4)
            val v = ByteBuffer.allocateDirect(width * height / 4)
            while (y.hasRemaining()) y.put(luma.toByte())
            while (u.hasRemaining()) u.put(128.toByte())
            while (v.hasRemaining()) v.put(128.toByte())
            y.rewind(); u.rewind(); v.rewind()
            val count = live.incrementAndGet()
            peak.updateAndGet { maxOf(it, count) }
            val buffer = JavaI420Buffer.wrap(width, height, y, width, u, width / 2, v, width / 2,
                Runnable { live.decrementAndGet() })
            return VideoFrame(buffer, 0, System.nanoTime())
        }
        try {
            check(surfaceReady.await(5, TimeUnit.SECONDS))
            SystemClock.sleep(1000)
            renderer.addFrameListener({ stallEntered.countDown(); SystemClock.sleep(120) }, 0f)
            val first = frame(30)
            try { renderer.onFrame(first) } finally { first.release() }
            check(stallEntered.await(2, TimeUnit.SECONDS))
            val start = SystemClock.uptimeMillis()
            repeat(160) { index ->
                val wait = start + index * 1000L / 240 - SystemClock.uptimeMillis()
                if (wait > 0) SystemClock.sleep(wait)
                val next = frame(40 + index % 150)
                try { renderer.onFrame(next) } finally { next.release() }
            }
            SystemClock.sleep(500)
            // Single small readback of our own synthetic white sentinel, never screen contents.
            renderer.addFrameListener({ bitmap ->
                if (bitmap != null) { finalPixel = bitmap.getPixel(0, 0); bitmap.recycle() }
                finishedPixel.countDown()
            }, .02f)
            val last = frame(235)
            try { renderer.onFrame(last) } finally { last.release() }
            check(finishedPixel.await(2, TimeUnit.SECONDS))
            SystemClock.sleep(50)
            check(live.get() == 0) { "Retained frame references did not drain" }
            check(peak.get() <= 3) { "Unexpected renderer retained-frame buildup" }
            check(Color.red(finalPixel) > 230 && Color.green(finalPixel) > 230 && Color.blue(finalPixel) > 230) { "Latest sentinel did not render" }
        } catch (error: Exception) { failure = error.javaClass.simpleName + ": " + error.message }
        main.post {
            ticking = false; Choreographer.getInstance().removeFrameCallback(vsync)
            val report = JSONObject().apply {
                put("mode", "burst"); put("trial", trial); put("recordedAtEpochMs", System.currentTimeMillis())
                put("error", failure ?: JSONObject.NULL); put("submittedFrames", 162)
                put("requestedBurstFps", 240); put("renderThreadStallMs", 120)
                put("peakLiveBufferObjects", peak.get()); put("liveBufferObjectsAfterDrain", live.get())
                put("latestSentinelRgb", "${Color.red(finalPixel)},${Color.green(finalPixel)},${Color.blue(finalPixel)}")
                put("scope", "visible SurfaceViewRenderer retained-reference pressure and synthetic sentinel recovery")
                put("excludes", "texture decode,internet,actual heap residency,physical input-to-photon")
            }
            File(filesDir, "ghost-render-burst-$trial.json").writeText(report.toString(2))
            File(filesDir, "ghost-render-stage.txt").writeText("finished-burst-$trial")
            label.text = "Renderer stress test finished. Numeric report saved."
        }
    }
}
