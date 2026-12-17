package com.droidlink.app

/** Keeps short trigger taps from being coalesced away by the 10 ms latest-state analog limiter. */
object AnalogPulsePolicy {
    private val TRIGGER_AXES = intArrayOf(4, 5)
    const val PEAK_DELTA = 0.25f

    /** True when [pending] holds a trigger press that was never sent and [next] would replace it with a release. */
    fun wouldEraseTriggerPeak(lastSent: FloatArray?, pending: FloatArray, next: FloatArray): Boolean = TRIGGER_AXES.any { i ->
        i < pending.size && i < next.size &&
            pending[i] - (lastSent?.getOrNull(i) ?: 0f) >= PEAK_DELTA &&
            pending[i] - next[i] >= PEAK_DELTA
    }
}
