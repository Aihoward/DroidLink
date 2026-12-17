package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class LatestAnalogUpdateTest {
    @Test fun finalNeutralIsDeliveredWithoutAnotherInputEvent() {
        var now = 100L
        var task: Runnable? = null
        var delay = 0L
        val sent = mutableListOf<Pair<Float, Long>>()
        val updates = LatestAnalogUpdate(10, { now }, { r, d -> task = r; delay = d }, { task = null }) { v, t -> sent += v[0] to t }
        updates.offer(floatArrayOf(1f), 100)
        now = 103
        updates.offer(floatArrayOf(0f), 103)
        assertEquals(7L, delay)
        assertEquals(1, sent.size)
        now = 110
        task!!.run()
        assertEquals(listOf(1f to 100L, 0f to 103L), sent)
    }

    @Test fun burstKeepsOneCallbackAndNewestState() {
        var now = 100L
        var task: Runnable? = null
        var schedules = 0
        val sent = mutableListOf<Float>()
        val updates = LatestAnalogUpdate(10, { now }, { r, _ -> task = r; schedules++ }, {}) { v, _ -> sent += v[0] }
        updates.offer(floatArrayOf(0f), now)
        for (i in 1..9) { now = 100L + i; updates.offer(floatArrayOf(i.toFloat()), now) }
        assertEquals(1, schedules)
        now = 110
        task!!.run()
        assertEquals(listOf(0f, 9f), sent)
    }

    @Test fun resetCancelsPendingStateAndMakesNextSessionImmediate() {
        var now = 100L
        var task: Runnable? = null
        var cancelled = 0
        val sent = mutableListOf<Float>()
        val updates = LatestAnalogUpdate(10, { now }, { r, _ -> task = r }, { cancelled++ }) { v, _ -> sent += v[0] }
        updates.offer(floatArrayOf(1f), now)
        now++
        updates.offer(floatArrayOf(2f), now)
        updates.reset()
        task!!.run() // Even a callback already dequeued cannot replay old state.
        updates.offer(floatArrayOf(3f), now)
        assertEquals(1, cancelled)
        assertEquals(listOf(1f, 3f), sent)
    }
}
