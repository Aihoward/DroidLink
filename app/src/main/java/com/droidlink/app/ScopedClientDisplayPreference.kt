package com.droidlink.app

import android.util.Log
import android.view.Display
import android.view.Window

/** A reversible per-window hint. Android retains authority over actual refresh/power limits. */
class ScopedClientDisplayPreference(private val window: Window, private val display: Display?) {
    private var previous: Int? = null
    private var requested: Int? = null

    fun request(profile: String): Boolean {
        if (requested != null || display == null) return false
        fun candidate(mode: Display.Mode) = DisplayModeCandidate(mode.modeId, mode.physicalWidth, mode.physicalHeight, mode.refreshRate)
        val selected = LowLatencyDisplayPolicy.select(profile, candidate(display.mode), display.supportedModes.map(::candidate)) ?: return false
        val attributes = window.attributes
        previous = attributes.preferredDisplayModeId
        attributes.preferredDisplayModeId = selected.id
        window.attributes = attributes
        requested = selected.id
        Log.d("DroidLink", "CLIENT_DISPLAY_PREFERENCE: requestedHz=${selected.hz} modeId=${selected.id} scopedToVideo=true actualSelectionByAndroid=true")
        return true
    }

    fun restore() {
        val id = requested ?: return
        val attributes = window.attributes
        if (attributes.preferredDisplayModeId == id) {
            attributes.preferredDisplayModeId = previous ?: 0
            window.attributes = attributes
        }
        previous = null; requested = null
    }
}
