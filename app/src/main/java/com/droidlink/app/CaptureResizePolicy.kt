package com.droidlink.app

/** Use the actual captured region, which may change independently of the Activity. */
object CaptureResizePolicy {
    fun target(width: Int, height: Int, profile: String, currentWidth: Int, currentHeight: Int): Pair<Int, Int>? {
        if (width < 2 || height < 2) return null
        val size = StreamingPresetPolicy.captureSize(width, height, profile)
        return size.takeUnless { it.first == currentWidth && it.second == currentHeight }
    }
}
