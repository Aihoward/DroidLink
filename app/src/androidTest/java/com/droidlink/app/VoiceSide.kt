package com.droidlink.app

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/** A steady tone in place of the microphone, delivered at the speed of a real one. */
class TestTone(private val hz: Double) : VoiceInput {
    @Volatile var on = true
    @Volatile var reads = 0
    private var t = 0
    private var next = 0L
    override fun read(target: ByteBuffer, bytes: Int): Boolean {
        val now = SystemClock.elapsedRealtimeNanos()
        if (next == 0L || now - next > 50_000_000L) next = now
        next += 10_000_000L
        ((next - now) / 1_000_000L).takeIf { it > 0 }?.let(Thread::sleep)
        target.clear(); target.order(java.nio.ByteOrder.nativeOrder())
        for (i in 0 until bytes / 2) { t++; target.putShort((if (on) sin(2 * PI * hz * t / 48_000) * 9_000 else 0.0).toInt().toShort()) }
        reads++
        return true
    }
}

/** One player's complete voice connection. */
class VoiceSide(offers: Boolean, val tone: TestTone, dsp: VoiceDsp?, private val handler: Handler) {
    lateinit var other: VoiceSide
    @Volatile var heard = -100f
    @Volatile var heardAt = 0L
    /** Ports this side can receive on. */
    val ports: MutableSet<String> = java.util.Collections.synchronizedSet(sortedSetOf())
    // The canceller treats a constant test tone as echo, so the measured side runs without it.
    val engine = VoiceEngine(InstrumentationRegistry.getInstrumentation().targetContext, tone, dsp, softwareEcho = !offers) { handler.post(it) }
    val media: VoiceEngine.PeerMedia = engine.media({ link }, ::send) { heard = it; if (it > -40f) heardAt = SystemClock.elapsedRealtime() }
    val link: VoiceLink = VoiceLink(offers, ::send, media, { delay, action -> handler.postDelayed(action, delay) }) {}
    fun send(text: String) { handler.post {
        val signal = VoiceSignal.decode(text) ?: error("Rejected own signal ${text.take(40)}")
        if (signal is VoiceSignal.Ice && " udp " in signal.candidate) ports += signal.candidate.split(' ')[5]
        other.link.onSignal(signal)
    } }
}

/** Two players talking without a pause, for measuring what voice costs the game. */
class VoicePair {
    private val thread = HandlerThread("lab-voice").apply { start() }
    private val handler = Handler(thread.looper)
    private val dsp = VoiceDsp().also { it.configure(VoiceSettings(mode = VoiceMode.PUSH_TO_TALK), held = true, guard = true) }
    val host = VoiceSide(true, TestTone(440.0), dsp, handler)
    val joiner = VoiceSide(false, TestTone(700.0), null, handler)
    init {
        host.other = joiner; joiner.other = host
        handler.post { listOf(host, joiner).forEach { it.link.setLocal(VoiceSignal.State(true, false, false)) } }
        val end = SystemClock.elapsedRealtime() + 15_000
        while (host.link.state != VoiceLinkState.CONNECTED || joiner.link.state != VoiceLinkState.CONNECTED) { check(SystemClock.elapsedRealtime() < end); SystemClock.sleep(20) }
    }
    fun stats() { handler.post { joiner.media.refreshStats() } }
    fun bitrate(bps: Int) { handler.post { host.media.setBitrate(bps); joiner.media.setBitrate(bps) } }
    fun close() {
        handler.post { host.link.close(); joiner.link.close(); host.engine.dispose(); joiner.engine.dispose(); dsp.release(); thread.quitSafely() }
        thread.join(5_000)
    }
}
