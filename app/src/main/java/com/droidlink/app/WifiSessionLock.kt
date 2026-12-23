package com.droidlink.app

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log

/**
 * Stops the Wi-Fi radio from sleeping between packets during a session. Power saving can hold a packet until
 * the radio next wakes, which shows up as uneven delay. Android applies the low-latency mode only while the
 * app is in front with the screen on. A host plays another app, so the older high-performance mode is held too.
 */
class WifiSessionLock(context: Context) {
    private val locks = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, WifiManager.WIFI_MODE_FULL_HIGH_PERF).map { mode ->
            wifi.createWifiLock(mode, "DroidLink:session-$mode").apply { setReferenceCounted(false) }
        }
    }.getOrElse { Log.w("DroidLink", "WIFI_SESSION_LOCK: unavailable", it); emptyList() }

    val held get() = locks.isNotEmpty() && locks.all { it.isHeld }

    fun set(active: Boolean) {
        locks.forEach { lock ->
            runCatching { if (active && !lock.isHeld) lock.acquire() else if (!active && lock.isHeld) lock.release() }
                .onFailure { Log.w("DroidLink", "WIFI_SESSION_LOCK: active=$active failed", it) }
        }
        Log.d("DroidLink", "WIFI_SESSION_LOCK: active=$active held=$held")
    }
}
