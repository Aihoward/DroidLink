package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class FriendPolicyTest {
    private val self = "a".repeat(28)
    private val other = "b".repeat(28)
    @Test fun idsAreExactAndCannotTargetSelfOrDatabasePaths() {
        assertTrue(FriendPolicy.canRequest(self, other))
        assertFalse(FriendPolicy.canRequest(self, self))
        assertFalse(FriendPolicy.canRequest(self, "../friendProfiles"))
        assertFalse(FriendPolicy.canRequest(self, "short"))
        assertEquals("${self}:${other}", FriendPolicy.requestKey(self, other))
        assertEquals(FriendPolicy.requestKey(self, other), FriendPolicy.requestKey(other, self))
        assertNotEquals(FriendPolicy.requestKey(self + "_", other), FriendPolicy.requestKey(self, "_" + other))
    }
    @Test fun expiryUsesServerTimeAndRejectsFutureTimestamps() {
        assertTrue(FriendPolicy.fresh(1_000L, 121_000L, FriendPolicy.INVITE_TTL_MS))
        assertFalse(FriendPolicy.fresh(1_000L, 121_001L, FriendPolicy.INVITE_TTL_MS))
        assertFalse(FriendPolicy.fresh(10_000L, 9_000L, FriendPolicy.INVITE_TTL_MS))
    }
    @Test fun relationshipMembershipIsSymmetric() {
        val edge = FriendRelationship(self, other, "accepted")
        assertEquals(other, edge.other(self))
        assertEquals(self, edge.other(other))
    }
}
