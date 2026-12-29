package com.droidlink.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference

/**
 * Runs only while voice chat is on. Android requires it to use the microphone while the host is inside a game, and its
 * notification always shows whether the microphone is on, with buttons to mute and to leave. Separate from the screen
 * sharing service, so neither can stop the other.
 */
class VoiceChatService : Service() {
    private var bubble: VoiceBubble? = null
    private var foreground = false
    // The buttons use a broadcast: starting a microphone service again from the background could be refused by Android.
    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_MUTE -> manager?.get()?.toggleMuted()
                ACTION_LEAVE -> manager?.get()?.disable("left from the notification")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, buttons, IntentFilter().apply { addAction(ACTION_MUTE); addAction(ACTION_LEAVE) }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        if (!foreground) try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTIFICATION, notification(ui), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION, notification(ui))
            foreground = true
        } catch (error: Exception) {
            // Without this Android still allows the microphone while DroidLink itself is on screen.
            Log.w("DroidLink", "VOICE_SERVICE_LIMITED: ${error.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        show(ui)
        return START_NOT_STICKY
    }

    private fun notification(state: VoiceUi): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "DroidLink Voice Chat", NotificationManager.IMPORTANCE_LOW))
        fun action(name: String, code: Int) = PendingIntent.getBroadcast(this, code, Intent(name).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val silent = state.muted || state.deafened
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (state.mic == MicState.LIVE) android.R.drawable.ic_btn_speak_now else android.R.drawable.ic_lock_silent_mode)
            .setContentTitle(if (state.enabled) state.mic.label else "Voice chat")
            .setContentText(state.status)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, if (silent) "Unmute" else "Mute", action(ACTION_MUTE, 1)).build())
            .addAction(Notification.Action.Builder(null, "Leave voice", action(ACTION_LEAVE, 2)).build())
            .build()
    }

    private var shown: Triple<MicState, String, Boolean>? = null

    private fun show(state: VoiceUi) {
        val key = Triple(state.mic, state.status, state.muted || state.deafened)
        if (state.enabled && key != shown) {
            shown = key
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state))
        }
        val current = manager?.get()
        val wanted = state.enabled && current?.settings?.floatingButton == true && Settings.canDrawOverlays(this)
        if (wanted && bubble == null) bubble = runCatching { VoiceBubble(this, current!!) }.getOrNull()
        if (!wanted) { bubble?.remove(); bubble = null }
        bubble?.show(state)
    }

    override fun onTaskRemoved(rootIntent: Intent?) { manager?.get()?.disable("app closed"); stopSelf() }

    override fun onDestroy() {
        if (running === this) running = null
        bubble?.remove(); bubble = null
        unregisterReceiver(buttons)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "DroidLinkVoice"
        private const val NOTIFICATION = 1002
        private const val ACTION_MUTE = "com.droidlink.app.VOICE_MUTE"
        private const val ACTION_LEAVE = "com.droidlink.app.VOICE_LEAVE"
        private var manager: WeakReference<VoiceChatManager>? = null
        private var running: VoiceChatService? = null
        private var ui = VoiceUi()

        /** Must be called while DroidLink is on screen. Android does not allow a microphone service to start later. */
        fun start(context: Context, owner: VoiceChatManager) {
            manager = WeakReference(owner)
            try { ContextCompat.startForegroundService(context, Intent(context, VoiceChatService::class.java)) }
            catch (error: Exception) { Log.w("DroidLink", "VOICE_SERVICE_NOT_STARTED: ${error.message}") }
        }
        fun stop(context: Context) { context.stopService(Intent(context, VoiceChatService::class.java)) }
        /** Main thread. */
        fun publish(state: VoiceUi) { ui = state; running?.show(state) }
    }
}

/**
 * Optional small button over other apps, for the host while a game is open. It takes no keyboard or controller focus and
 * covers only its own few pixels. Tap to mute, or hold to talk in push-to-talk mode. Drag to move.
 */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
private class VoiceBubble(context: Context, private val manager: VoiceChatManager) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val shape = GradientDrawable().apply { cornerRadius = 22 * density; setColor(0xB0111411.toInt()) }
    private val view = TextView(context).apply {
        gravity = Gravity.CENTER; textSize = 11f; typeface = Typeface.DEFAULT_BOLD; background = shape; setTextColor(Color.WHITE)
    }
    private val place = WindowManager.LayoutParams((58 * density).toInt(), (34 * density).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = (12 * density).toInt(); y = (72 * density).toInt() }

    init {
        var startX = 0f; var startY = 0f; var fromX = 0; var fromY = 0; var moved = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = event.rawX; startY = event.rawY; fromX = place.x; fromY = place.y; moved = false; manager.talk(true) }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX; val dy = event.rawY - startY
                    if (moved || dx * dx + dy * dy > 144 * density * density) {
                        moved = true; place.x = (fromX + dx).toInt(); place.y = (fromY + dy).toInt()
                        runCatching { windows.updateViewLayout(view, place) }
                    }
                }
                MotionEvent.ACTION_UP -> { manager.talk(false); if (!moved && manager.settings.mode == VoiceMode.OPEN_MIC) manager.toggleMuted() }
                MotionEvent.ACTION_CANCEL -> manager.talk(false)
            }
            true
        }
        windows.addView(view, place)
    }

    fun show(state: VoiceUi) {
        val off = state.mic != MicState.LIVE
        view.text = when {
            state.muted || state.deafened -> "MUTED"
            off -> "VOICE"
            state.peers.values.any { it.speaking } -> "◀ ◀"
            manager.settings.mode == VoiceMode.PUSH_TO_TALK -> if (state.talking) "TALK" else "HOLD"
            else -> "MIC"
        }
        view.contentDescription = state.mic.label
        shape.setStroke((2 * density).toInt(), when {
            state.muted || state.deafened -> 0xFFFF6B6B.toInt()
            state.speaking -> 0xFF39FF14.toInt()
            off -> 0xFF777777.toInt()
            else -> 0xFF2C6E2C.toInt()
        })
        view.visibility = View.VISIBLE
    }

    fun remove() { manager.talk(false); runCatching { windows.removeView(view) } }
}
