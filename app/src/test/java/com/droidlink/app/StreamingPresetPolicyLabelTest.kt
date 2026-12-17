package com.droidlink.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamingPresetPolicyLabelTest {
    @Test fun lowLatencyIsShownAsCompetitiveWithoutChangingStoredKey() {
        assertEquals("Competitive", StreamingPresetPolicy.label("Low Latency"))
        assertEquals("Low Latency", StreamingPresetPolicy.normalize("Low Latency"))
        assertEquals("Auto", StreamingPresetPolicy.label("Auto"))
        assertEquals("Balanced", StreamingPresetPolicy.label("Balanced"))
    }
}
