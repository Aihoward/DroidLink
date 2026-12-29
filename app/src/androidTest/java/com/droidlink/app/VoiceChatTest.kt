package com.droidlink.app

import android.Manifest
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/**
 * Two real voice engines on one device with real WebRTC, Opus and encryption over a local connection. The microphone is
 * replaced by a known signal. This proves the sound path and its cleanup, not echo or sound quality on real hardware.
 */
@RunWith(AndroidJUnit4::class)
class VoiceChatTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun result(text: String) = Log.i("VoiceChatTest", "VOICE_RESULT $text")

    private class Tone(private val hz: Double) : VoiceInput {
        @Volatile var on = true
        @Volatile var reads = 0
        private var t = 0
        private var next = 0L
        override fun read(target: ByteBuffer, bytes: Int): Boolean {
            val now = SystemClock.elapsedRealtimeNanos()
            if (next == 0L || now - next > 50_000_000L) next = now
            next += 10_000_000L
            ((next - now) / 1_000_000L).takeIf { it > 0 }?.let(Thread::sleep)
            target.clear()
            for (i in 0 until bytes / 2) { t++; target.putShort((if (on) sin(2 * PI * hz * t / 48_000) * 9_000 else 0.0).toInt().toShort()) }
            reads++
            return true
        }
    }

    private inner class Side(val offers: Boolean, val tone: Tone, val dsp: VoiceDsp?, val handler: Handler) {
        lateinit var other: Side
        @Volatile var heard = -100f
        @Volatile var heardAt = 0L
        val engine = VoiceEngine(context, tone, dsp, softwareEcho = !offers) { handler.post(it) } // The canceller treats a constant test tone as echo, so the measured side runs without it.
        val media: VoiceEngine.PeerMedia = engine.media({ link }, ::send) { heard = it; if (it > -40f) heardAt = SystemClock.elapsedRealtime() }
        val link: VoiceLink = VoiceLink(offers, ::send, media, { delay, action -> handler.postDelayed(action, delay) }) {}
        fun send(text: String) { handler.post { VoiceSignal.decode(text)?.let(other.link::onSignal) ?: error("Rejected own signal ${text.take(40)}") } }
    }

    private fun waitFor(what: String, ms: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!condition()) { if (SystemClock.elapsedRealtime() > end) fail("Timed out: $what"); Thread.sleep(5) }
    }

    @Test fun voiceTravelsBothWaysAndRecovers() {
        val thread = HandlerThread("voice-test").also { it.start() }; val handler = Handler(thread.looper)
        val dsp = VoiceDsp().also { it.configure(VoiceSettings(mode = VoiceMode.PUSH_TO_TALK, noise = NoiseLevel.OFF, autoGain = false), held = true, guard = false) }
        val host = Side(true, Tone(440.0), dsp, handler); val joiner = Side(false, Tone(700.0), null, handler)
        host.other = joiner; joiner.other = host
        val before = SystemClock.elapsedRealtime()
        handler.post { listOf(host, joiner).forEach { it.link.setLocal(VoiceSignal.State(true, false, false)) } }
        waitFor("voice connection") { host.link.state == VoiceLinkState.CONNECTED && joiner.link.state == VoiceLinkState.CONNECTED }
        result("connect_ms=${SystemClock.elapsedRealtime() - before}")
        waitFor("host heard by joiner") { joiner.heard > -30f }; waitFor("joiner heard by host") { host.heard > -30f }
        result("host_level_db=${joiner.heard} joiner_level_db=${host.heard}")

        // The processing hook gets the sound in the form it expects.
        assertTrue("WebRTC sound format changed", dsp.working); val frames = dsp.levels().frames; Thread.sleep(500); assertTrue(dsp.levels().frames - frames in 35..65)
        assertTrue("sound scale changed: ${dsp.levels().inputDb}", dsp.levels().inputDb in -18f..-12f)

        // Delay from microphone to the other side's sound output, without network, microphone and speaker hardware.
        val delays = (1..12).map {
            host.tone.on = false; waitFor("silence") { joiner.heard < -60f }; Thread.sleep(300L + it * 7)
            val start = SystemClock.elapsedRealtime(); host.tone.on = true
            waitFor("tone") { joiner.heardAt >= start && joiner.heard > -40f }; joiner.heardAt - start
        }.sorted()
        result("software_delay_ms median=${delays[6]} max=${delays.last()} includes=processing+opus+jitter_buffer")

        // Push-to-talk released: nothing leaves the device although the microphone still delivers sound.
        dsp.configure(VoiceSettings(mode = VoiceMode.PUSH_TO_TALK), held = false, guard = false)
        waitFor("released talk button") { joiner.heard < -60f }
        dsp.configure(VoiceSettings(mode = VoiceMode.PUSH_TO_TALK, noise = NoiseLevel.OFF), held = true, guard = false)
        waitFor("pressed talk button") { joiner.heard > -30f }

        // The joiner's voice connection dies. Voice comes back alone.
        handler.post { joiner.media.close(); joiner.link.onMedia(joiner.link.epoch, VoiceMediaState.FAILED) }
        val broken = SystemClock.elapsedRealtime(); joiner.heard = -100f
        waitFor("recovery", 20_000) { joiner.link.epoch >= 2 && joiner.link.state == VoiceLinkState.CONNECTED && joiner.heard > -30f }
        result("recover_ms=${SystemClock.elapsedRealtime() - broken}")

        // Turning voice off stops the sound and the microphone feed.
        handler.post { joiner.link.setLocal(VoiceSignal.State(false, false, false)) }
        waitFor("off") { host.link.state == VoiceLinkState.WAITING }; Thread.sleep(300); val reads = host.tone.reads; Thread.sleep(400)
        assertEquals("microphone feed still running", reads, host.tone.reads)
        handler.post { host.link.close(); joiner.link.close(); host.engine.dispose(); joiner.engine.dispose(); dsp.release(); thread.quitSafely() }
        thread.join(5_000); assertFalse(thread.isAlive)
    }

    @Test fun startingAndStoppingManyTimesLeavesNothingBehind() {
        fun cycle() {
            val dsp = VoiceDsp(); val engine = VoiceEngine(context, Tone(440.0), dsp, false) {}
            engine.dispose(); dsp.release()
        }
        repeat(3) { cycle() }; Thread.sleep(500)
        fun threads() = java.io.File("/proc/self/task").list()!!.size
        val threads = threads(); val memory = android.os.Debug.getNativeHeapAllocatedSize()
        repeat(40) { cycle() }; Thread.sleep(1_000)
        val grown = (android.os.Debug.getNativeHeapAllocatedSize() - memory) / 1024
        result("cycles=40 threads_before=$threads threads_after=${threads()} native_growth_kb=$grown")
        assertTrue("threads leaked", threads() <= threads + 3); assertTrue("memory leaked: $grown KB", grown < 4_096)
    }

    @Test fun voiceStartsOffAndNeverOpensTheMicrophoneAlone() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val states = java.util.concurrent.CopyOnWriteArrayList<VoiceUi>()
        val manager = VoiceChatManager(context) { states += it; VoiceChatService.publish(it) }
        val sent = java.util.concurrent.CopyOnWriteArrayList<String>()
        val audio = context.getSystemService(AudioManager::class.java)
        try {
            manager.attach(2, true) { sent += it; true }
            waitFor("announced as off") { "S|0|0|0" in sent }
            manager.signal(2, "S|1|0|0"); waitFor("friend waiting") { states.lastOrNull()?.peers?.get(2)?.ready == true }
            Thread.sleep(500); assertFalse(states.last().enabled); assertEquals(MicState.OFF, states.last().mic); assertTrue(audio.activeRecordingConfigurations.isEmpty())
            instrumentation.runOnMainSync { manager.enable() }
            waitFor("voice on") { "S|1|0|0" in sent && states.last().enabled }
            waitFor("offer") { sent.any { it.startsWith("O|1|") } }
            assertTrue("microphone opened before anyone could hear", audio.activeRecordingConfigurations.isEmpty())
            assertEquals("game sound mode changed", AudioManager.MODE_NORMAL, audio.mode)
            manager.setMuted(true); waitFor("muted") { "S|1|1|0" in sent && states.last().mic == MicState.MUTED }
            repeat(50) { manager.toggleMuted() }; waitFor("still muted after 50 toggles") { states.last().muted }
            manager.disable("test"); waitFor("off") { !states.last().enabled && sent.last().startsWith("S|0") }
            assertTrue(audio.activeRecordingConfigurations.isEmpty())
        } finally { manager.release() }
    }

    @Test fun microphoneTestOpensAndClosesTheMicrophone() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val microphone = VoiceMicrophone({ it.run() }, {})
        val opened = runCatching { microphone.open(deviceEcho = false, preferred = null) }
        val buffer = ByteBuffer.allocateDirect(960)
        val read = opened.isSuccess && (1..20).all { microphone.read(buffer, 960) }
        microphone.close(); assertFalse(microphone.isOpen); assertFalse(microphone.read(buffer, 960)); microphone.close()
        val audio = context.getSystemService(AudioManager::class.java)
        waitFor("microphone released", 3_000) { audio.activeRecordingConfigurations.isEmpty() }
        result("emulator_microphone opened=${opened.isSuccess} read=$read")
    }
}
