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
        assertTrue(FriendPolicy.fresh(9_200L, 9_000L, FriendPolicy.INVITE_TTL_MS))
        assertFalse(FriendPolicy.fresh(10_000L, 9_000L, FriendPolicy.INVITE_TTL_MS))
    }
    @Test fun relationshipMembershipIsSymmetric() {
        val edge = FriendRelationship(self, other, "accepted")
        assertEquals(other, edge.other(self))
        assertEquals(self, edge.other(other))
    }

    @Test fun localBuildSkipsRelayAndSeparatesGuestCodes() {
        assertTrue(BuildConfig.FRIENDS_LOCAL)
        assertTrue(FriendPolicy.protectedCode("012345"))
        assertFalse(FriendPolicy.protectedCode("123456"))
        assertFalse(FriendPolicy.protectedCode("01234/"))
        var local = false
        TurnServerManager.fetchIceServers { local = it.getOrThrow().isEmpty() }
        assertTrue(local)
    }

    @Test fun handlesAreExactAndDoNotChangeCaseSensitiveIds() {
        assertEquals("@pilot_3", FriendPolicy.lookup(" @Pilot_3 "))
        assertEquals(self.uppercase(), FriendPolicy.lookup(self.uppercase()))
        listOf("player", "a", "@9foo", "@a", "@a/b", "@test.me", "@test user", "@@" + self).forEach {
            assertNull(FriendPolicy.lookup(it))
        }
    }

    @Test fun namesAreSearchableInAnyCaseAndIdsStayExact() {
        assertEquals("cam pelz", FriendPolicy.nameTerm("  Cam   PELZ "))
        assertEquals("ca", FriendPolicy.nameTerm("Ca"))
        listOf("", "c", "@cam", self, "x".repeat(25)).forEach { assertNull(FriendPolicy.nameTerm(it)) }
        assertTrue(FriendPolicy.searchable("Cam") && FriendPolicy.searchable("@cam") && FriendPolicy.searchable(self))
        assertFalse(FriendPolicy.searchable("c") || FriendPolicy.searchable("@c"))
    }

    @Test fun staleAndDisconnectedDevicesCannotAdvertiseAvailability() {
        val now = 500_000L
        val devices = listOf("online" to now,"playing" to now - 300L,"hosting" to 1L)
        assertEquals("unknown", FriendPolicy.availability(devices,now,false))
        assertEquals("playing", FriendPolicy.availability(devices,now,true))
        assertEquals("unknown", FriendPolicy.availability(devices,now + FriendPolicy.PRESENCE_TTL_MS + 1,true))
        assertEquals("quiet",FriendPolicy.availability(devices + ("quiet" to now),now,true))
    }

    @Test fun emptyHostAndStartingGuestAreBusy() {
        assertEquals("busy",FriendPolicy.sessionStatus("client",false,false,true,false))
        assertEquals("hosting",FriendPolicy.sessionStatus("host",false,true,true,false))
        assertEquals("playing",FriendPolicy.sessionStatus("client",true,false,false,false))
        assertEquals("busy",FriendPolicy.sessionStatus("disconnecting",false,false,false,false))
        assertEquals("online",FriendPolicy.sessionStatus("menu",false,false,false,true))
    }
}
