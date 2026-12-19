package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class VideoRecoveryPolicyTest {
    private fun sample(ms: Long, decoded: Long, packets: Long) =
        BetaDiagnostics(statsUpdatedAtMs = ms, connectionState = "CONNECTED", framesDecoded = decoded,
            packetsReceived = packets, hasDecodedFrameCounter = true)

    @Test fun sustainedPacketsWithoutDecodeTriggerRecovery() {
        val p = VideoRecoveryPolicy()
        assertFalse(p.observe(sample(1_000, 20, 100), false))
        assertFalse(p.observe(sample(6_000, 20, 200), false))
        assertTrue(p.observe(sample(11_000, 20, 300), false))
    }

    @Test fun staticScreenAndMissingStatsAreNotAFreeze() {
        val p = VideoRecoveryPolicy()
        assertFalse(p.observe(sample(1_000, 20, 100), false))
        assertFalse(p.observe(sample(6_000, 20, 100), false))
        assertFalse(p.observe(sample(11_000, 20, 100), false))
        assertFalse(p.observe(sample(16_000, 20, 100).copy(hasDecodedFrameCounter = false), true))
        assertFalse(p.observe(sample(30_000, 20, 200), true))
    }

    @Test fun videoProgressAndResetClearStallEvidence() {
        val p = VideoRecoveryPolicy()
        p.observe(sample(1_000, 20, 100), true)
        p.observe(sample(6_000, 20, 200), true)
        assertFalse(p.observe(sample(11_000, 21, 300), true))
        assertFalse(p.observe(sample(16_000, 21, 400), true))
        assertFalse(p.observe(sample(21_000, 1, 10), true))
        p.reset()
        assertFalse(p.observe(sample(100_000, 2, 20), true))
    }

    @Test fun rendererWatchdogRequiresActualRecentInputAfterLastFrame() {
        assertTrue(VideoRecoveryPolicy.rendererStalled(15_000, 4_000, 13_000))
        assertFalse(VideoRecoveryPolicy.rendererStalled(15_000, 4_000, 3_000))
        assertFalse(VideoRecoveryPolicy.rendererStalled(15_000, 4_000, 5_000))
        assertFalse(VideoRecoveryPolicy.rendererStalled(15_000, 0, 13_000))
        assertFalse(VideoRecoveryPolicy.rendererStalled(15_000, 10_000, 13_000))
    }
}
