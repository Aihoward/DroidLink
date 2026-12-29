package com.droidlink.app

import android.util.Log
import org.webrtc.ExternalAudioProcessingFactory
import java.nio.ByteBuffer

/**
 * Noise suppression, speech gate, echo guard and levelling for this player's own microphone. See voice_dsp.c.
 * WebRTC calls [process] on its recording thread, after its own echo canceller. Nothing is stored or logged but levels.
 */
class VoiceDsp : ExternalAudioProcessingFactory.AudioProcessing {
    class Levels(val inputDb: Float, val speech: Float, val couplingDb: Float, val open: Boolean, val echoBlocked: Boolean, val frames: Long)

    private val lock = Any()
    private var handle = nativeCreate()
    @Volatile private var unsupported = false
    /** False if WebRTC hands over audio in a form this code does not know. Voice then works without extra filtering. */
    val working get() = !unsupported

    init { check(handle != 0L) { "Voice processing could not start" } }

    fun configure(settings: VoiceSettings, held: Boolean, guard: Boolean) = use {
        nativeConfigure(it, settings.noise.native, settings.sensitivity, VoicePolicy.gate(settings.mode, held), guard && settings.echo != EchoMode.OFF, settings.autoGain)
    }
    // These two are called by the game's sound and controller threads, so they only leave a note and never wait.
    @Volatile private var playedDb = -100f
    @Volatile private var pressed = false
    /** Loudness of what this device is playing. */
    fun playing(levelDb: Float) { if (levelDb > playedDb) playedDb = levelDb }
    fun button() { pressed = true }
    fun reset() = use { nativeReset(it) }
    fun levels(): Levels = FloatArray(6).let { v ->
        use { nativeStats(it, v) }
        Levels(v[0], v[1], v[2], v[3] > 0f, v[4] > 0f, v[5].toLong())
    }

    override fun initialize(sampleRateHz: Int, numChannels: Int) { check(sampleRateHz, numChannels) }
    override fun reset(newRate: Int) { check(newRate, 1) }
    private fun check(rate: Int, channels: Int) {
        unsupported = rate != RATE
        Log.d("DroidLink", "VOICE_DSP_FORMAT: rate=$rate channels=$channels supported=${!unsupported}")
    }

    override fun process(numBands: Int, numFrames: Int, buffer: ByteBuffer) {
        if (unsupported) return
        if (numFrames != FRAME || !processFrame(buffer)) {
            unsupported = true
            Log.w("DroidLink", "VOICE_DSP_UNSUPPORTED: bands=$numBands frames=$numFrames bytes=${buffer.capacity()}")
        }
    }

    /** 10 ms of mono 48 kHz float samples in the 16-bit range, changed in place. */
    fun processFrame(buffer: ByteBuffer): Boolean = synchronized(lock) {
        if (handle == 0L) return false
        nativeReference(handle, playedDb); playedDb = -100f
        if (pressed) { pressed = false; nativeButton(handle) }
        nativeProcess(handle, buffer)
    }
    fun release() = synchronized(lock) { if (handle != 0L) nativeDestroy(handle); handle = 0L }
    private inline fun use(block: (Long) -> Unit) = synchronized(lock) { if (handle != 0L) block(handle) }

    companion object {
        const val RATE = 48_000
        const val FRAME = 480
        init { System.loadLibrary("droidlink_voice") }
        fun level16(buffer: ByteBuffer, samples: Int): Float = nativeLevel16(buffer, samples)
        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeConfigure(handle: Long, noise: Int, sensitivity: Int, gate: Int, guard: Boolean, gain: Boolean)
        @JvmStatic private external fun nativeReference(handle: Long, db: Float)
        @JvmStatic private external fun nativeButton(handle: Long)
        @JvmStatic private external fun nativeProcess(handle: Long, buffer: ByteBuffer): Boolean
        @JvmStatic private external fun nativeStats(handle: Long, out: FloatArray)
        @JvmStatic private external fun nativeLevel16(buffer: ByteBuffer, count: Int): Float
    }
}
