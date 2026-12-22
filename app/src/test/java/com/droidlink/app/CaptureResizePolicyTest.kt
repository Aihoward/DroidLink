package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class CaptureResizePolicyTest {
    @Test fun rotationResizesEvenWhenTheActivityStaysLandscape() {
        assertEquals(720 to 1280, CaptureResizePolicy.target(1080, 1920, "Auto", 1280, 720))
        assertEquals(1920 to 1080, CaptureResizePolicy.target(2560, 1440, "Sharper Video", 1080, 1920))
    }

    @Test fun repeatedOrInvalidNotificationsDoNotReconfigureCapture() {
        assertNull(CaptureResizePolicy.target(1920, 1080, "Auto", 1280, 720))
        assertNull(CaptureResizePolicy.target(0, 1080, "Auto", 1280, 720))
        assertNull(CaptureResizePolicy.target(1920, 1, "Auto", 1280, 720))
    }

    @Test fun smallerCapturedRegionIsNotUpscaled() {
        assertEquals(640 to 480, CaptureResizePolicy.target(640, 480, "Sharper Video", 1920, 1080))
    }

    @Test fun lowLatencyReducesFramesBeforeResolutionAndRetainsBandwidthEscape() {
        val intermediate = VideoQualityPolicy.lowLatencyTarget(60, 2)
        assertEquals(30, intermediate.maxFps)
        assertEquals(1.0, intermediate.scaleResolutionDownBy, 0.001)
        val worst = VideoQualityPolicy.lowLatencyTarget(60, 3)
        assertTrue(worst.scaleResolutionDownBy > 1.0)
        assertTrue(worst.maxBitrateBps < intermediate.maxBitrateBps)
    }
}
