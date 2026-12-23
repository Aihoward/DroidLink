package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class HostLinkGuardTest {
    private val ceiling = 8_000_000

    /** Feeds one sample a second and returns the time of each change. */
    private fun HostLinkGuard.feed(fromSecond: Int, rtts: List<Double>, sent: Long = 4_000_000) =
        rtts.mapIndexedNotNull { i, rtt -> (fromSecond + i).takeIf { observe(it * 1_000L, rtt, sent, ceiling) } }

    @Test fun aSteadyLongDistanceConnectionIsLeftAlone() {
        val guard = HostLinkGuard()
        assertTrue(guard.feed(0, List(60) { if (it % 2 == 0) 180.0 else 205.0 }).isEmpty())
        assertNull(guard.capBps)
    }
    @Test fun oneSpikeIsIgnored() {
        val guard = HostLinkGuard()
        assertTrue(guard.feed(0, List(20) { if (it == 10) 300.0 else 25.0 }).isEmpty())
    }
    @Test fun aGrowingQueueCutsBelowWhatWasSentWithinTwoSamples() {
        val guard = HostLinkGuard()
        assertEquals(listOf(11), guard.feed(0, List(10) { 25.0 } + listOf(120.0, 160.0)))
        assertEquals(3_000_000, guard.capBps)
    }
    @Test fun cutsStopAtTheFloor() {
        val guard = HostLinkGuard()
        guard.feed(0, List(5) { 25.0 } + List(60) { 400.0 }, sent = 1_300_000)
        assertEquals(HostLinkGuard.FLOOR_BPS, guard.capBps)
    }
    @Test fun qualityReturnsSlowlyAndTheExtraLimitEndsAtFullQuality() {
        val guard = HostLinkGuard()
        guard.feed(0, List(5) { 25.0 } + List(4) { 200.0 })
        val low = guard.capBps!!
        guard.feed(9, List(6) { 26.0 })
        assertTrue(guard.capBps!! > low && guard.capBps!! < low * 1.2)
        guard.feed(15, List(80) { 26.0 })
        assertNull(guard.capBps)
    }
    @Test fun aLastingRouteChangeBecomesTheNewNormal() {
        val guard = HostLinkGuard()
        guard.feed(0, List(5) { 25.0 } + List(240) { 140.0 })
        assertNull(guard.capBps)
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
