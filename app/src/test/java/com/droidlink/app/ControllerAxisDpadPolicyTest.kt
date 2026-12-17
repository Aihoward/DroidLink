package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class ControllerAxisDpadPolicyTest {
    @Test fun analogHeartbeatKeepsAuthoritativeHeldDpadAndOtherAxes() {
        val axes = floatArrayOf(.5f, -.25f, .75f, 0f, .8f, .2f, 0f, 0f)
        ControllerAxisDpadPolicy.preserveReliableDpad(axes, DpadState(1, -1))
        assertArrayEquals(floatArrayOf(.5f, -.25f, .75f, 0f, .8f, .2f, 1f, -1f), axes, 0f)
    }
    @Test fun reliableReleaseClearsDpadOnFollowingAnalogUpdate() {
        val axes = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 1f, -1f)
        ControllerAxisDpadPolicy.preserveReliableDpad(axes, DpadState())
        assertArrayEquals(FloatArray(8), axes, 0f)
    }
}
