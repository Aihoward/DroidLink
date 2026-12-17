package com.droidlink.app

object ControllerAxisDpadPolicy {
    /** V3 carries D-pad on the reliable channel; analog snapshots must not clear its held state. */
    fun preserveReliableDpad(axes: FloatArray, dpad: DpadState) {
        axes[6] = dpad.x.toFloat()
        axes[7] = dpad.y.toFloat()
    }
}
