package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class IceAdmissionTest {
    @Test fun duplicatesAndFloodsAreRejected() {
        val a = IceAdmission()
        assertTrue(a.accept("x", 0))
        assertFalse(a.accept("x", 1))
        repeat(SessionSecurityPolicy.MAX_PENDING_ICE - 1) { assertTrue(a.accept("c$it", 2)) }
        assertFalse(a.accept("one too many", 3))
    }

    @Test fun aLongSessionKeepsAcceptingNewNetworks() {
        val a = IceAdmission()
        repeat(SessionSecurityPolicy.MAX_PENDING_ICE) { a.accept("c$it", 0) }
        assertFalse(a.accept("new", IceAdmission.WINDOW_MS))
        assertTrue(a.accept("new", IceAdmission.WINDOW_MS + 1))
    }
}
