package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AnalogFreshnessTest {
    @Test fun highRttEstimateCannotDiscardFreshAuthoritativeState() {
        assertTrue(ControllerTransportPolicy.estimatedPacketAgeMs(0, 1000) > 300)
        assertFalse(ControllerTransportPolicy.shouldDropBackloggedAnalog(0, floatArrayOf(.5f)))
    }
    @Test fun neutralIsAppliedEvenWhenSenderCaptureWasBacklogged() {
        assertFalse(ControllerTransportPolicy.shouldDropBackloggedAnalog(1000, FloatArray(8)))
    }
    @Test fun knownLocalCaptureBacklogStillBoundsOldNonneutralUpdates() {
        assertFalse(ControllerTransportPolicy.shouldDropBackloggedAnalog(300, floatArrayOf(.5f)))
        assertTrue(ControllerTransportPolicy.shouldDropBackloggedAnalog(301, floatArrayOf(.5f)))
    }
}
