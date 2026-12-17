package com.droidlink.app

data class DisplayModeCandidate(val id: Int, val width: Int, val height: Int, val hz: Float)

object LowLatencyDisplayPolicy {
    /** Only the 120Hz class was measured on Odin; preserve resolution and avoid downshifting. */
    fun select(profile: String, current: DisplayModeCandidate, modes: List<DisplayModeCandidate>): DisplayModeCandidate? {
        if (profile != "Low Latency") return null
        return modes.filter {
            it.id > 0 && it.width == current.width && it.height == current.height &&
                it.hz.isFinite() && it.hz in 119f..121f && it.hz + .5f >= current.hz
        }.maxByOrNull { it.hz }
    }
}
