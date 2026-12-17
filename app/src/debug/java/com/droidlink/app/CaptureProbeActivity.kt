package com.droidlink.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import org.webrtc.*
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Debug-only, consented local capture/stream probe. No recording or off-device peer. */
class CaptureProbeActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var capture: ScreenCapturerAndroid? = null
    private var helper: SurfaceTextureHelper? = null
    private var factory: PeerConnectionFactory? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var egl: EglBase? = null
    private var permission: Intent? = null
    private var receiverRegistered = false
    private var startedAt = 0L
    private val captured = AtomicInteger()
    private val adapted = AtomicInteger()
    private val intervals = LatencyWindow(2048)
    private var previousFrameNs = 0L
    private var forward: ForwardFirstCapturerObserver? = null
    private var finished = false
    private val worker = Executors.newSingleThreadExecutor()
    private var loopback: LocalVideoLoopback? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private lateinit var pattern: Pattern
    private val ready = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ScreenCaptureService.ACTION_READY && capture == null && permission != null) startProbe()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        pattern = Pattern(this)
        setContentView(pattern)
        registerReceiver(ready, IntentFilter(ScreenCaptureService.ACTION_READY), RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        if (state != null) {
            pattern.status = "Test interrupted. Return and restart to request fresh capture consent."
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        File(filesDir, "ghost-capture-stage.txt").writeText("awaiting-screen-consent")
        val consent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
        @Suppress("DEPRECATION")
        startActivityForResult(consent, 47)
    }

    @Deprecated("Debug probe uses platform result callback")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request != 47) return
        if (result != RESULT_OK || data == null) {
            File(filesDir, "ghost-capture-stage.txt").writeText("consent-declined")
            pattern.status = "Screen sharing was not approved. No capture started."
            pattern.invalidate()
            Log.i("GhostProjectionTest", "CONSENT_DECLINED")
            return
        }
        permission = data
        File(filesDir, "ghost-capture-stage.txt").writeText("consent-approved-starting-service")
        startForegroundService(Intent(this, ScreenCaptureService::class.java))
    }

    private fun startProbe() {
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(applicationContext)
                .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS).createInitializationOptions())
            egl = EglBase.create()
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl!!.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl!!.eglBaseContext))
                .createPeerConnectionFactory()
            source = factory!!.createVideoSource(true)
            val metrics = resources.displayMetrics
            val scale = minOf(1.0, 1280.0 / maxOf(metrics.widthPixels, metrics.heightPixels))
            val width = ((metrics.widthPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
            val height = ((metrics.heightPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
            captureWidth = width; captureHeight = height
            source!!.adaptOutputFormat(width, height, 60)
            helper = SurfaceTextureHelper.create("GhostConsentedCapture", egl!!.eglBaseContext)
            forward = ForwardFirstCapturerObserver(source!!.capturerObserver, {
                val now = System.nanoTime()
                if (previousFrameNs != 0L) intervals.recordMicros((now - previousFrameNs) / 1000)
                previousFrameNs = now
                captured.incrementAndGet()
            }, { Log.w("GhostProjectionTest", "OPTIONAL_DIAGNOSTIC_FAILURE", it) })
            track = factory!!.createVideoTrack("ghost-local-projection", source)
            track!!.addSink { adapted.incrementAndGet() }
            loopback = LocalVideoLoopback(factory!!)
            File(filesDir, "ghost-capture-stage.txt").writeText("connecting-local-stream")
            pattern.status = "Preparing local encoder, RTP and decoder..."
            pattern.invalidate()
            worker.execute {
                try {
                    loopback!!.start(track!!)
                    handler.post { if (!finished) beginCapture() }
                } catch (error: Exception) {
                    handler.post { finishProbe("local pipeline setup failed") }
                }
            }
        } catch (error: Exception) {
            Log.e("GhostProjectionTest", "PROBE_FAILED ${error.javaClass.simpleName}")
            finishProbe("capture failed")
        }
    }

    private fun beginCapture() {
        try {
            capture = ScreenCapturerAndroid(permission!!, object : MediaProjection.Callback() {
                override fun onStop() { handler.post { finishProbe("projection stopped") } }
            })
            capture!!.initialize(helper, applicationContext, forward)
            startedAt = SystemClock.elapsedRealtime()
            capture!!.startCapture(captureWidth, captureHeight, 60)
            File(filesDir, "ghost-capture-stage.txt").writeText("capturing-for-30-seconds")
            pattern.status = "CAPTURING: 30-second local test. Local-only video test. No recording saved."
            pattern.running = true
            pattern.invalidate()
            Log.i("GhostProjectionTest", "START width=$captureWidth height=$captureHeight requestedFps=60 durationSeconds=30")
            handler.postDelayed({ finishProbe("automatic timeout") }, 30_000)
            handler.postDelayed(statsTick, 5_000)
        } catch (error: Exception) { finishProbe("capture failed") }
    }

    private val statsTick = object : Runnable {
        override fun run() {
            if (finished) return
            worker.execute { loopback?.sample(SystemClock.elapsedRealtime() - startedAt) }
            handler.postDelayed(this, 5_000)
        }
    }

    private fun finishProbe(reason: String) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        pattern.running = false
        val elapsed = if (startedAt == 0L) 0L else SystemClock.elapsedRealtime() - startedAt
        try { capture?.stopCapture() } catch (_: Exception) { }
        try { capture?.dispose() } catch (_: Exception) { }
        capture = null
        try { helper?.dispose() } catch (_: Exception) { }
        helper = null
        stopService(Intent(this, ScreenCaptureService::class.java))
        val active = loopback
        if (active != null) {
            worker.execute {
                val stats = try { active.stopAndReport(elapsed) }
                    catch (error: Exception) { JSONObject().put("status", "local-stream-stats-failed") }
                handler.post { persistAndRelease(reason, elapsed, stats) }
                worker.shutdown()
            }
        } else {
            persistAndRelease(reason, elapsed, null)
            worker.shutdown()
        }
    }

    private fun persistAndRelease(reason: String, elapsed: Long, streaming: JSONObject?) {
        try { track?.dispose() } catch (_: Exception) { }
        try { source?.dispose() } catch (_: Exception) { }
        try { factory?.dispose() } catch (_: Exception) { }
        try { egl?.release() } catch (_: Exception) { }
        track = null; source = null; factory = null; egl = null
        stopService(Intent(this, ScreenCaptureService::class.java))
        run {
            val report = JSONObject().apply {
                put("recordedAtEpochMs", System.currentTimeMillis())
                put("reason", reason)
                put("captureStarted", startedAt != 0L)
                put("durationMs", elapsed)
                put("width", captureWidth); put("height", captureHeight)
                put("requestedFps", 60)
                put("capturedFrames", captured.get()); put("adaptedFrames", adapted.get())
                put("captureIntervalUs", JSONObject(intervals.snapshotJson()))
                put("sampledSourceForwardUs", forward?.forwardDurations?.snapshotJson()?.let(::JSONObject) ?: JSONObject.NULL)
                put("scope", "consented-MediaProjection-hardware-preferred-local-RTP-decode")
                put("localStreaming", streaming ?: JSONObject.NULL)
                put("excludes", "internet,remote-device,game,input-to-screen,renderer,display")
            }
            // App-private, numeric diagnostic report only. Never store screen pixels or consent token.
            val temporary = File(filesDir, "ghost-stream-report.tmp")
            temporary.writeText(report.toString(2))
            check(temporary.renameTo(File(filesDir, "ghost-stream-report.json")))
            File(filesDir, "ghost-capture-stage.txt").writeText("finished-report-saved")
        }
        loopback = null
        permission = null
        Log.i("GhostProjectionTest", "STREAM_RESULT reason=$reason durationMs=$elapsed captured=${captured.get()} adapted=${adapted.get()} report=ghost-stream-report.json")
        pattern.status = "TEST FINISHED. Screen capture stopped. You can return to DroidLink."
        pattern.invalidate()
    }

    override fun onDestroy() {
        finishProbe("activity destroyed")
        if (receiverRegistered) unregisterReceiver(ready)
        super.onDestroy()
    }

    private class Pattern(context: Context) : View(context) {
        var status = "Approve Android screen sharing to begin the local test."
        var running = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.rgb(12, 20, 30))
            paint.color = Color.CYAN
            val x = (SystemClock.uptimeMillis() % 2000) / 2000f * width
            canvas.drawRect(x, height * .4f, x + 100, height * .8f, paint)
            paint.color = Color.WHITE; paint.textSize = 28f
            canvas.drawText(status, 28f, 70f, paint)
            if (running) postInvalidateOnAnimation()
        }
    }
}
