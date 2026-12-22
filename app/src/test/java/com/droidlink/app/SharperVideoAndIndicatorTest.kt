package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class SharperVideoAndIndicatorTest {
    @Test fun capturePreservesAspectRatioAndDoesNotUpscale() {
        assertEquals(1920 to 1080, StreamingPresetPolicy.captureSize(2560, 1440, "Sharper Video"))
        assertEquals(1080 to 1920, StreamingPresetPolicy.captureSize(1440, 2560, "Sharper Video"))
        assertEquals(1280 to 720, StreamingPresetPolicy.captureSize(1280, 720, "Sharper Video"))
        assertEquals(1280 to 720, StreamingPresetPolicy.captureSize(2560, 1440, "Low Latency"))
        val (w, h) = StreamingPresetPolicy.captureSize(2401, 1081, "Sharper Video")
        assertTrue(w <= 1920 && w % 2 == 0 && h % 2 == 0)
        assertEquals(2401.0 / 1081, w.toDouble() / h, .02)
    }

    @Test fun sharperRelievesEncoderPressureWithoutChangingLowLatencyTargets() {
        val targets = (0..4).map { VideoQualityPolicy.sharperTarget(60, it) }
        assertEquals(18_000_000, targets.first().maxBitrateBps)
        assertTrue(targets.zipWithNext().all { (a, b) -> b.maxBitrateBps < a.maxBitrateBps && b.maxFps <= a.maxFps && b.scaleResolutionDownBy >= a.scaleResolutionDownBy })
        assertEquals(1.0, targets[2].scaleResolutionDownBy, .001)
        val overloaded = VideoQualityPolicy.senderPressure(targets[2], 20.0, 30.0, 35.0, "cpu", 25.0, 2.0, 0.0, 15_000_000.0)
        assertEquals(VideoPressure.ENCODER, overloaded)
        assertEquals(VideoAdaptationAction.DEGRADE, VideoQualityPolicy.sharperAction(2, 3, 0, 15_000))
        assertEquals(VideoAdaptationAction.HOLD, VideoQualityPolicy.sharperAction(0, 2, 0, 20_000))
        assertEquals(VideoAdaptationAction.HOLD, VideoQualityPolicy.sharperAction(4, 10, 0, 20_000))
        assertEquals(VideoAdaptationAction.HOLD, VideoQualityPolicy.sharperAction(3, 0, 9, 44_999))
        assertEquals(VideoAdaptationAction.RECOVER, VideoQualityPolicy.sharperAction(3, 0, 9, 45_000))
        assertEquals(3_500_000, VideoQualityPolicy.lowLatencyTarget(60, 0).maxBitrateBps)
        assertEquals("Sharper Video", StreamingPresetPolicy.normalize("Sharper Video"))
    }

    private val connected = BetaDiagnostics(connectionState = "CONNECTED", statsUpdatedAtMs = 5_000, rttMs = 20.0, jitterMs = 2.0, recentPacketLossPercent = 0.0,
        decodedResolution = "1920×1080", encodedResolution = "1280×720", receiveFps = 58.0, encodeFps = 30.0)

    @Test fun disconnectedAndMissingOrStaleMeasurementsNeverLookExcellent() {
        assertEquals("OFFLINE", ConnectionIndicatorPolicy.quality(connected.copy(connectionState = "DISCONNECTED"), 6_000))
        assertEquals("CONNECTING", ConnectionIndicatorPolicy.quality(connected.copy(connectionState = "CONNECTING"), 6_000))
        assertEquals("CONNECTED", ConnectionIndicatorPolicy.quality(connected.copy(rttMs = null), 6_000))
        assertEquals("CONNECTED", ConnectionIndicatorPolicy.quality(connected.copy(recentPacketLossPercent = null), 6_000))
        assertEquals("STATS UNAVAILABLE", ConnectionIndicatorPolicy.quality(connected, 21_000))
        assertEquals("STATS UNAVAILABLE", ConnectionIndicatorPolicy.quality(connected.copy(statsUpdatedAtMs = 0, connectionStateChangedAtMs = 1_000), 21_000))
        assertEquals("MEASURING", ConnectionIndicatorPolicy.quality(connected.copy(statsUpdatedAtMs = 0), 6_000))
        assertEquals("Video stats unavailable", ConnectionIndicatorPolicy.video(connected, true, 21_000))
    }

    @Test fun videoLineNeverStaysOnMeasuringAndShowsAFrozenDecoder() {
        val waiting = connected.copy(statsUpdatedAtMs = 0, connectionStateChangedAtMs = 1_000)
        assertEquals("Video measuring…", ConnectionIndicatorPolicy.video(waiting, true, 6_000))
        assertEquals("Video stats unavailable", ConnectionIndicatorPolicy.video(waiting, true, 16_001))
        assertEquals("No video connection", ConnectionIndicatorPolicy.video(connected.copy(connectionState = "FAILED"), true, 6_000))
        assertEquals("Waiting for connection", ConnectionIndicatorPolicy.video(connected.copy(connectionState = "CONNECTING"), true, 6_000))
        assertEquals("1920×1080 · 0 FPS", ConnectionIndicatorPolicy.video(connected.copy(decodeFps = 0.0), true, 6_000))
    }

    @Test fun qualityUsesRecentLossAndVideoUsesActualDirection() {
        assertEquals("EXCELLENT", ConnectionIndicatorPolicy.quality(connected, 6_000))
        assertEquals("POOR", ConnectionIndicatorPolicy.quality(connected.copy(recentPacketLossPercent = 9.0), 6_000))
        assertEquals("FAIR", ConnectionIndicatorPolicy.quality(connected.copy(jitterMs = 40.0), 6_000))
        assertEquals("GOOD", ConnectionIndicatorPolicy.quality(connected.copy(rttMs = 85.0), 6_000))
        assertEquals("1920×1080 · 58 FPS", ConnectionIndicatorPolicy.video(connected, true, 6_000))
        assertEquals("1280×720 · 30 FPS", ConnectionIndicatorPolicy.video(connected, false, 6_000))
    }
}
