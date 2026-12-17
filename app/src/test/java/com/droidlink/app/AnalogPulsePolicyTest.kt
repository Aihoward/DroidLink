package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AnalogPulsePolicyTest {
    private fun axes(lt: Float = 0f, rt: Float = 0f, lx: Float = 0f) = floatArrayOf(lx, 0f, 0f, 0f, lt, rt, 0f, 0f)

    @Test fun unsentTriggerTapIsDetected() {
        assertTrue(AnalogPulsePolicy.wouldEraseTriggerPeak(axes(), axes(rt = 1f), axes()))
        assertTrue(AnalogPulsePolicy.wouldEraseTriggerPeak(null, axes(lt = .8f), axes(lt = .1f)))
    }
    @Test fun alreadySentPressOrContinuedPressIsNotForced() {
        assertFalse(AnalogPulsePolicy.wouldEraseTriggerPeak(axes(rt = 1f), axes(rt = 1f), axes()))
        assertFalse(AnalogPulsePolicy.wouldEraseTriggerPeak(axes(), axes(rt = .6f), axes(rt = .9f)))
    }
    @Test fun smallTriggerNoiseAndStickFlicksAreNotForced() {
        assertFalse(AnalogPulsePolicy.wouldEraseTriggerPeak(axes(), axes(rt = .2f), axes()))
        assertFalse(AnalogPulsePolicy.wouldEraseTriggerPeak(axes(), axes(lx = 1f), axes()))
    }
    @Test fun limiterDeliversTapPressBeforeReleaseInsideOneWindow() {
        var now = 0L; var task: Runnable? = null
        val sent = mutableListOf<Float>()
        val updates = LatestAnalogUpdate(10, { now }, { r, _ -> task = r }, { task = null }) { v, _ -> sent += v[5] }
        updates.deliverBeforeReplace = AnalogPulsePolicy::wouldEraseTriggerPeak
        updates.offer(axes(), 0)          // sent immediately
        now = 3; updates.offer(axes(rt = 1f), 3)   // inside window: pending
        now = 6; updates.offer(axes(), 6)          // would erase the press
        assertEquals(listOf(0f, 1f), sent)
        now = 16; task!!.run()
        assertEquals(listOf(0f, 1f, 0f), sent)
    }
    @Test fun limiterWithoutPolicyKeepsOriginalCoalescing() {
        var now = 0L; var task: Runnable? = null
        val sent = mutableListOf<Float>()
        val updates = LatestAnalogUpdate(10, { now }, { r, _ -> task = r }, { task = null }) { v, _ -> sent += v[5] }
        updates.offer(axes(), 0); now = 3; updates.offer(axes(rt = 1f), 3); now = 6; updates.offer(axes(), 6)
        now = 10; task!!.run()
        assertEquals(listOf(0f, 0f), sent)
    }
}
