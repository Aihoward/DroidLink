package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class HostLinkGuardTest {
    private val ceiling = 8_000_000
    private var clock = 0L

    /** Feeds one sample every half second and returns how many changed the ceiling. */
    private fun HostLinkGuard.feed(seconds: Double, sent: Long = 4_000_000, rtt: (Int) -> Double): Int =
        (0 until (seconds * 2).toInt()).count { clock += HostLinkGuard.SAMPLE_MS; observe(clock, rtt(it), sent, ceiling) }

    @Test fun aSteadyLongDistanceConnectionIsLeftAlone() {
        val guard = HostLinkGuard()
        assertEquals(0, guard.feed(60.0) { if (it % 2 == 0) 180.0 else 225.0 })
        assertNull(guard.capBps)
    }
    @Test fun aShortBumpIsIgnored() {
        val guard = HostLinkGuard()
        assertEquals(0, guard.feed(20.0) { if (it in 10..11) 90.0 else 25.0 })
    }
    @Test fun aSlowlyGrowingQueueCutsBelowWhatWasSent() {
        val guard = HostLinkGuard()
        guard.feed(5.0) { 25.0 }
        assertEquals(1, guard.feed(1.5) { 70.0 })
        assertEquals(3_000_000, guard.capBps)
    }
    @Test fun aSuddenLargeQueueCutsAtOnce() {
        val guard = HostLinkGuard()
        guard.feed(5.0) { 25.0 }
        assertEquals(1, guard.feed(0.5, sent = 7_000_000) { 200.0 })
        assertEquals(3_500_000, guard.capBps)
    }
    @Test fun cutsStopAtTheFloor() {
        val guard = HostLinkGuard()
        guard.feed(5.0) { 25.0 }
        guard.feed(6.0, sent = 1_600_000) { 400.0 - it }
        assertEquals(HostLinkGuard.FLOOR_BPS, guard.capBps)
    }
    @Test fun qualityReturnsSlowlyAndTheLimitEndsAtFullQuality() {
        val guard = HostLinkGuard()
        guard.feed(5.0) { 25.0 }; guard.feed(1.0) { 200.0 }
        val low = guard.capBps!!
        assertEquals(0, guard.feed(4.5) { 26.0 })
        guard.feed(1.5) { 26.0 }
        assertTrue(guard.capBps!! > low && guard.capBps!! < low * 1.2)
        guard.feed(60.0) { 26.0 }
        assertNull(guard.capBps)
    }
    @Test fun delayThatSendingLessCannotFixGivesQualityBackAndStopsTrying() {
        val guard = HostLinkGuard()
        guard.feed(5.0) { 25.0 }
        guard.feed(12.0) { 140.0 }
        assertNull(guard.capBps)
        assertEquals(0, guard.feed(45.0) { 140.0 })
    }
    @Test fun missingMeasurementsChangeNothing() {
        val guard = HostLinkGuard()
        assertFalse(guard.observe(0, null, 1, ceiling)); assertFalse(guard.observe(1, 0.0, 1, ceiling)); assertFalse(guard.observe(2, Double.NaN, 1, ceiling))
    }
}

class ButtonLossProbeTest {
    private val queue = mutableListOf<Pair<Long, Runnable>>()
    private var sticks = 0
    private val probe = ButtonLossProbe({ r, d -> queue += d to r }, { r -> queue.removeAll { it.second === r } }) { sticks++ }

    @Test fun eachPressRepeatsTheStickStateAFewTimes() {
        probe.buttonSent()
        assertEquals(ButtonLossProbe.DELAYS_MS, queue.map { it.first })
        queue.toList().forEach { it.second.run() }
        assertEquals(ButtonLossProbe.DELAYS_MS.size, sticks)
    }
    @Test fun fastPressesNeverPileUp() {
        repeat(50) { probe.buttonSent() }
        assertEquals(ButtonLossProbe.DELAYS_MS.size, queue.size)
        probe.stop()
        assertTrue(queue.isEmpty())
    }
}
