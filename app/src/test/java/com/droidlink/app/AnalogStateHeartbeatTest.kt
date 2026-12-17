package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AnalogStateHeartbeatTest {
    @Test fun startingFromDigitalInputDoesNotOverwriteKnownAnalogState() {
        var task: Runnable? = null; var observed = 0f
        val heartbeat = AnalogStateHeartbeat(250, { 250L }, { r, _ -> task = r }, {}) { values, _ -> observed = values[0] }
        heartbeat.ensureStarted(floatArrayOf(0f))
        heartbeat.update(floatArrayOf(.8f))
        heartbeat.ensureStarted(floatArrayOf(0f))
        task!!.run()
        assertEquals(.8f, observed, 0f)
        heartbeat.stop()
    }
    @Test fun idleControllerResendsLatestKnownStateWithFreshLocalSendTime() {
        var time = 0L; var task: Runnable? = null
        val sent = mutableListOf<Pair<Float, Long>>()
        val heartbeat = AnalogStateHeartbeat(250, { time }, { r, delay -> assertEquals(250L, delay); task = r }, { task = null }) { values, stamp -> sent += values[0] to stamp }
        heartbeat.update(floatArrayOf(.5f)); time = 250; task!!.run()
        heartbeat.update(floatArrayOf(0f)); time = 500; task!!.run()
        assertEquals(listOf(.5f to 250L, 0f to 500L), sent)
        heartbeat.stop(); assertNull(task)
    }
    @Test fun transmittedStateRestartsTimerAndStopCannotReplayOldState() {
        var task: Runnable? = null; var cancellations = 0; var sends = 0
        val heartbeat = AnalogStateHeartbeat(250, { 0L }, { r, _ -> task = r }, { cancellations++; task = null }) { _, _ -> sends++ }
        heartbeat.update(floatArrayOf(1f)); val stale = task!!
        heartbeat.transmitted(); assertEquals(1, cancellations)
        heartbeat.stop(); stale.run(); assertEquals(0, sends); assertNull(task)
    }
    @Test fun stopInsideSendDoesNotScheduleAgain() {
        var task: Runnable? = null
        lateinit var heartbeat: AnalogStateHeartbeat
        heartbeat = AnalogStateHeartbeat(250, { 0L }, { r, _ -> task = r }, { task = null }) { _, _ -> heartbeat.stop() }
        heartbeat.update(floatArrayOf(1f)); val tick = task!!; task = null; tick.run(); assertNull(task)
    }
    @Test fun exactNeutralAlwaysPassesButTinyNonzeroNoiseRemainsFiltered() {
        assertTrue(AnalogChangePolicy.meaningful(floatArrayOf(.005f), floatArrayOf(0f)))
        assertTrue(AnalogChangePolicy.meaningful(floatArrayOf(Float.NaN), floatArrayOf(0f)))
        assertFalse(AnalogChangePolicy.meaningful(floatArrayOf(.5f), floatArrayOf(.505f)))
        assertFalse(AnalogChangePolicy.meaningful(floatArrayOf(0f), floatArrayOf(0f)))
    }
}
