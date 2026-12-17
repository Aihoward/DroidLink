package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AckTimingTest {
    @Test fun injectTimeIsCountedOnceNotOnTopOfHalfTheRoundTrip() {
        // 40 ms round trip of which 10 ms was the host injecting: network RTT 30, one-way 15.
        val timing = ControllerTransportPolicy.ackTiming(captureMs = 5, roundTripMs = 40, injectMs = 10)
        assertEquals(30L, timing.networkRttMs)
        assertEquals(20L, timing.packetAgeMs)      // 5 + 15
        assertEquals(30L, timing.controlPathMs)    // 5 + 15 + 10 (old formula gave 5 + 20 + 10 = 35)
    }
    @Test fun badOrClockSkewedInputsAreClamped() {
        val timing = ControllerTransportPolicy.ackTiming(captureMs = -3, roundTripMs = 4, injectMs = 9)
        assertEquals(0L, timing.networkRttMs)
        assertEquals(0L, timing.packetAgeMs)
        assertEquals(4L, timing.controlPathMs)
        assertEquals(0L, ControllerTransportPolicy.ackTiming(0, -5, -1).controlPathMs)
    }
    @Test fun zeroInjectMatchesPlainHalfRoundTrip() {
        val timing = ControllerTransportPolicy.ackTiming(captureMs = 2, roundTripMs = 50, injectMs = 0)
        assertEquals(50L, timing.networkRttMs); assertEquals(27L, timing.packetAgeMs); assertEquals(27L, timing.controlPathMs)
    }
}
