package com.droidlink.app

import android.media.MediaCodecList
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class GhostLocalDeviceTest {
    @Test fun idleAnalogHeartbeatUsesRealMainHandlerAndStopsCleanly() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val handler = Handler(Looper.getMainLooper())
        val count = java.util.concurrent.atomic.AtomicInteger()
        val done = CountDownLatch(2)
        lateinit var heartbeat: AnalogStateHeartbeat
        instrumentation.runOnMainSync {
            heartbeat = AnalogStateHeartbeat(250, { SystemClock.uptimeMillis() },
                { r, d -> handler.postDelayed(r, d); Unit }, { handler.removeCallbacks(it) }) { state, _ ->
                assertEquals(.5f, state[0], 0f)
                count.incrementAndGet(); done.countDown()
            }
            heartbeat.update(floatArrayOf(.5f))
        }
        try { assertTrue("Idle known state was not repeated", done.await(2, TimeUnit.SECONDS)) }
        finally { instrumentation.runOnMainSync { heartbeat.stop() } }
        val stoppedCount = count.get()
        SystemClock.sleep(350)
        assertEquals(stoppedCount, count.get())
    }
    @Test fun trailingNeutralReachesRealAndroidHandlerWithoutFurtherEvents() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val handler = Handler(Looper.getMainLooper())
        val latencies = LatencyWindow(40)
        repeat(40) {
            val received = CountDownLatch(1)
            var offeredAt = 0L
            lateinit var updates: LatestAnalogUpdate
            instrumentation.runOnMainSync {
                updates = LatestAnalogUpdate(10, { SystemClock.uptimeMillis() },
                    { r, d -> handler.postDelayed(r, d); Unit }, { handler.removeCallbacks(it) }) { values, _ ->
                    if (values[0] == 0f) {
                        latencies.recordMicros((SystemClock.elapsedRealtimeNanos() - offeredAt) / 1000)
                        received.countDown()
                    }
                }
                updates.offer(floatArrayOf(1f), SystemClock.uptimeMillis())
                offeredAt = SystemClock.elapsedRealtimeNanos()
                updates.offer(floatArrayOf(0f), SystemClock.uptimeMillis())
            }
            try { assertTrue("Final neutral never dispatched", received.await(1, TimeUnit.SECONDS)) }
            finally { instrumentation.runOnMainSync { updates.reset() } }
        }
        Log.i("GhostLocalTest", "SCHEDULER_NEUTRAL_DELAY_US ${latencies.snapshotJson()} scope=synthetic-main-handler excludes=physical-input+network+game+display")
    }

    @Test fun inspectControllerAndHardwareCodecCapabilities() {
        val devices = InputDevice.getDeviceIds().toList().mapNotNull(InputDevice::getDevice)
        val physical = devices.count { AndroidControllerDevicePolicy.isEligible(it.sources, it.isVirtual, it.name) }
        val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter {
            it.supportedTypes.any { type -> type.equals("video/avc", true) }
        }
        Log.i("GhostLocalTest", "CAPABILITIES eligibleControllers=$physical h264HardwareEncoders=${codecs.count { it.isEncoder && it.isHardwareAccelerated }} h264HardwareDecoders=${codecs.count { !it.isEncoder && it.isHardwareAccelerated }} scope=enumeration-not-throughput")
        assertTrue("No eligible built-in or attached controller", physical > 0)
        assertTrue("No H264 decoder", codecs.any { !it.isEncoder })
    }

    @Test fun nativeVirtualControllerCreatesWritesResetsAndCloses() {
        // Temporary P4 test device. Never touch the production app's controller handles.
        val backend = try { UinputVirtualGamepadBackend(RemotePlayerSlots.PLAYER_4) }
        catch (error: Exception) { assumeNoException("uinput unavailable to app UID", error); return }
        try {
            val context = ControllerEventContext("local-test", "synthetic", 4, 1, SystemClock.elapsedRealtime())
            assertTrue(backend.keyDown(context, KeyEvent.KEYCODE_BUTTON_A))
            assertTrue(backend.keyUp(context, KeyEvent.KEYCODE_BUTTON_A))
            val times = LatencyWindow(100)
            repeat(100) { i ->
                val start = SystemClock.elapsedRealtimeNanos()
                assertTrue(backend.updateAxes(context, if (i % 2 == 0) .5f else 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
                times.recordMicros((SystemClock.elapsedRealtimeNanos() - start) / 1000)
            }
            backend.resetNeutral("single-device automated test")
            Log.i("GhostLocalTest", "NATIVE_AXIS_WRITE_US ${times.snapshotJson()} scope=backend-call excludes=android-dispatch+game+display")
        } finally { backend.close() }
    }
}
