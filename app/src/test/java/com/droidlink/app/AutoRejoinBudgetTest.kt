package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AutoRejoinBudgetTest {
    private fun sample(ms: Long, decoded: Long) =
        BetaDiagnostics(statsUpdatedAtMs = ms, connectionState = "CONNECTED", framesDecoded = decoded, hasDecodedFrameCounter = true)

    @Test fun repeatedFailureCannotLoop() {
        val b = AutoRejoinBudget()
        assertTrue(b.tryUse())
        b.peerReplaced()
        assertFalse(b.tryUse())
        // Half a minute of video before failing again is not enough.
        for (i in 0..6L) b.observe(sample(1_000 + i * 5_000, 10 + i * 300))
        assertFalse(b.tryUse())
    }

    @Test fun aMinuteOfRealPlaybackAllowsAnotherRecoveryInALongSession() {
        val b = AutoRejoinBudget()
        assertTrue(b.tryUse())
        b.peerReplaced()
        for (i in 0..12L) b.observe(sample(1_000 + i * 5_000, 10 + i * 300))
        assertTrue(b.tryUse())
        assertFalse(b.tryUse())
    }

    @Test fun frozenVideoAndMissingMeasurementsNeverRearm() {
        val b = AutoRejoinBudget()
        b.tryUse()
        for (i in 0..60L) b.observe(sample(1_000 + i * 5_000, 50))
        assertFalse(b.tryUse())
        for (i in 0..20L) b.observe(sample(1_000_000 + i * 20_000, 50 + i))
        assertFalse(b.tryUse())
    }

    @Test fun aNewSessionStartsWithAFreshBudget() {
        val b = AutoRejoinBudget()
        b.tryUse()
        b.reset()
        assertTrue(b.tryUse())
    }
}
