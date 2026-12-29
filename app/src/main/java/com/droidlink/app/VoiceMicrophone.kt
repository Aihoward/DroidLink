package com.droidlink.app

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Where the voice engine gets its sound. Tests replace the microphone with a known signal. */
fun interface VoiceInput { fun read(target: ByteBuffer, bytes: Int): Boolean }

/**
 * The only place that opens the microphone for voice chat. Separate from the game sound capture in AudioStreamingManager.
 * [close] stops recording at once, from any thread, so muting never waits for the network or for WebRTC.
 */
class VoiceMicrophone(private val executor: java.util.concurrent.Executor, private val onSilenced: (Boolean) -> Unit) : VoiceInput {
    private val reading = ReentrantLock()
    @Volatile private var record: AudioRecord? = null
    private var effects = emptyList<AudioEffect>()
    private var callback: AudioManager.AudioRecordingCallback? = null
    @Volatile var failed = false; private set
    /** Set the moment a player mutes, before the microphone itself has finished closing. */
    @Volatile var silent = false
    val isOpen get() = record != null

    /** Returns whether the device's own echo canceller is running. Throws when the microphone cannot be opened. */
    @SuppressLint("MissingPermission") // The caller checks RECORD_AUDIO.
    fun open(deviceEcho: Boolean, preferred: AudioDeviceInfo?): Boolean {
        close()
        failed = false
        val minimum = AudioRecord.getMinBufferSize(VoiceDsp.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "Microphone format unavailable ($minimum)" }
        val next = AudioRecord.Builder()
            // VOICE_COMMUNICATION brings the echo canceller that knows everything the device plays, game included.
            // VOICE_RECOGNITION is unprocessed, for WebRTC's canceller. Using both at once would make them fight.
            .setAudioSource(if (deviceEcho) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(VoiceDsp.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(minimum, VoiceDsp.FRAME * 2 * 4))
            .build()
        try {
            check(next.state == AudioRecord.STATE_INITIALIZED) { "Microphone did not start" }
            preferred?.let(next::setPreferredDevice)
            val added = mutableListOf<AudioEffect>()
            var echo = false
            if (deviceEcho) {
                AcousticEchoCanceler.create(next.audioSessionId)?.let { it.enabled = true; echo = it.enabled; added += it }
                // DroidLink does these two itself.
                if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(next.audioSessionId)?.let { it.enabled = false; added += it }
                if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(next.audioSessionId)?.let { it.enabled = false; added += it }
            }
            effects = added
            next.startRecording()
            check(next.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Another app may be using the microphone" }
            val session = next.audioSessionId
            callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                    configs.firstOrNull { it.clientAudioSessionId == session }?.let { onSilenced(it.isClientSilenced) }
                }
            }.also { next.registerAudioRecordingCallback(executor, it) }
            record = next
            Log.d("DroidLink", "VOICE_MIC_OPENED: deviceEchoRequested=$deviceEcho deviceEchoActive=$echo")
            return echo
        } catch (error: Exception) {
            releaseEffects()
            runCatching { next.release() }
            throw error
        }
    }

    /** Fills [target] with 10 ms of sound. Returns false when the microphone is closed or has stopped working. */
    override fun read(target: ByteBuffer, bytes: Int): Boolean = reading.withLock {
        val current = record ?: return false
        val count = try { current.read(target, bytes, AudioRecord.READ_BLOCKING) } catch (_: IllegalStateException) { -1 }
        if (count == bytes) return !silent
        if (record === current && count < 0) failed = true
        false
    }

    fun close() {
        val current = record ?: return
        record = null
        runCatching { current.stop() } // Ends a read in progress on the recording thread.
        reading.withLock {
            callback?.let { runCatching { current.unregisterAudioRecordingCallback(it) } }
            callback = null
            releaseEffects()
            runCatching { current.release() }
        }
        Log.d("DroidLink", "VOICE_MIC_CLOSED")
    }

    private fun releaseEffects() { effects.forEach { runCatching { it.release() } }; effects = emptyList() }
}
