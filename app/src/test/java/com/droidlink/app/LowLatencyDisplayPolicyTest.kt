package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class LowLatencyDisplayPolicyTest {
    private val sixty = DisplayModeCandidate(1, 1080, 1920, 60f)
    private val fast = DisplayModeCandidate(2, 1080, 1920, 120f)
    @Test fun lowLatencyRequestsMeasuredSameResolutionMode() {
        assertEquals(fast, LowLatencyDisplayPolicy.select("Low Latency", sixty, listOf(sixty, fast)))
    }
    @Test fun otherProfilesLeaveModeToAndroid() {
        for (profile in listOf("Auto", "Balanced", "unknown")) assertNull(LowLatencyDisplayPolicy.select(profile, sixty, listOf(fast)))
    }
    @Test fun unsupportedOrDifferentResolutionDoesNotSwitch() {
        assertNull(LowLatencyDisplayPolicy.select("Low Latency", sixty, listOf(sixty)))
        assertNull(LowLatencyDisplayPolicy.select("Low Latency", sixty, listOf(fast.copy(width = 720))))
        assertNull(LowLatencyDisplayPolicy.select("Low Latency", sixty, listOf(fast.copy(hz = 90f))))
    }
    @Test fun fasterCurrentModeIsNeverDownshifted() {
        assertNull(LowLatencyDisplayPolicy.select("Low Latency", fast.copy(hz = 144f), listOf(fast)))
    }
    @Test fun invalidModeAndNonFiniteRateAreIgnored() {
        assertNull(LowLatencyDisplayPolicy.select("Low Latency", sixty, listOf(fast.copy(id = 0), fast.copy(hz = Float.NaN))))
    }
}
