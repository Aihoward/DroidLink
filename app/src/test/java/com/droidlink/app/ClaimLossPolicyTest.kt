package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class ClaimLossPolicyTest {
    @Test fun establishedPeersSurviveALostSignalingClaim() {
        listOf("CONNECTED", "DISCONNECTED", "FAILED").forEach { assertTrue(it, ClaimLossPolicy.keepPeer(it, false)) }
        listOf(null, "NEW", "CONNECTING", "CLOSED").forEach { assertFalse("$it", ClaimLossPolicy.keepPeer(it, false)) }
    }

    @Test fun aPlayerWhoLeftOnPurposeIsNotKept() {
        listOf("CONNECTED", "DISCONNECTED", "FAILED").forEach { assertFalse(it, ClaimLossPolicy.keepPeer(it, true)) }
    }

    @Test fun onlyADifferentPlayerTakesOverAKeptSeat() {
        assertFalse(ClaimLossPolicy.replaced(null, "a"))
        assertFalse(ClaimLossPolicy.replaced("a", "a"))
        assertTrue(ClaimLossPolicy.replaced("a", "b"))
    }
}
