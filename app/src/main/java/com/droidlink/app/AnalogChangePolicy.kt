package com.droidlink.app

object AnalogChangePolicy {
    fun meaningful(previous: FloatArray, next: FloatArray): Boolean = next.indices.any {
        previous[it].isNaN() || kotlin.math.abs(next[it] - previous[it]) >= .01f ||
            (next[it] == 0f && previous[it] != 0f)
    }
}
