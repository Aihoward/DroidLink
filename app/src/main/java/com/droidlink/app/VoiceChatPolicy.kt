package com.droidlink.app

import kotlin.math.log10

/** Decisions for voice chat that need no Android or WebRTC classes, so they can be unit tested. */
enum class VoiceMode { OPEN_MIC, PUSH_TO_TALK }
enum class NoiseLevel(val native: Int) { OFF(0), LIGHT(1), STANDARD(2) }
enum class EchoMode { AUTO, DEVICE, SOFTWARE, OFF }
enum class VoiceLinkState { WAITING, CONNECTING, CONNECTED, RECONNECTING }
enum class MicState(val label: String) {
    OFF("Microphone off"), MUTED("Muted"), READY("Ready, not listening yet"), LIVE("Microphone on"),
    CALL("Paused for a phone call"), BUSY("Another app is using the microphone"),
    BLOCKED("No sound. Check Android's microphone privacy switch."), DENIED("Microphone permission needed"),
    FAILED("Microphone unavailable")
}

data class VoiceSettings(
    val mode: VoiceMode = VoiceMode.OPEN_MIC,
    val sensitivity: Int = 50,
    val noise: NoiseLevel = NoiseLevel.STANDARD,
    val echo: EchoMode = EchoMode.AUTO,
    val autoGain: Boolean = true,
    val volume: Float = 1f,
    val pushToTalkKey: Int = 0,
    val bluetoothMic: Boolean = false,
    val floatingButton: Boolean = false
) {
    fun normalized() = copy(sensitivity = sensitivity.coerceIn(0, 100), volume = if (volume.isNaN()) 1f else volume.coerceIn(0f, MAX_VOLUME))
    companion object { const val MAX_VOLUME = 2f }
}

data class VoicePeerUi(val link: VoiceLinkState = VoiceLinkState.WAITING, val ready: Boolean = false,
                       val muted: Boolean = false, val deafened: Boolean = false, val speaking: Boolean = false)

data class VoiceUi(
    val enabled: Boolean = false,
    val muted: Boolean = false,
    val deafened: Boolean = false,
    val talking: Boolean = false,
    val mic: MicState = MicState.OFF,
    val peers: Map<Int, VoicePeerUi> = emptyMap(),
    val speaking: Boolean = false,
    val echoControl: String = "Off",
    val output: String = "Speaker",
    val loudEcho: Boolean = false,
    val rttMs: Int? = null,
    val testing: Boolean = false,
    val inputDb: Float = -100f,
    val gateOpen: Boolean = false,
    val echoCheck: String = ""
) {
    /** False when nobody in the session has a version with voice chat. */
    val available get() = peers.isNotEmpty()
    val connected get() = peers.values.any { it.link == VoiceLinkState.CONNECTED }
    val status: String get() = when {
        peers.isEmpty() && enabled -> "Waiting for a player with voice chat"
        peers.isEmpty() -> "No connected player has voice chat yet. It needs DroidLink 4.2."
        !enabled && peers.values.any { it.ready } -> "Another player is waiting to talk"
        !enabled -> "Voice chat is off"
        connected -> "Voice connected"
        peers.values.any { it.link == VoiceLinkState.RECONNECTING } -> "Reconnecting voice. The game is not affected."
        peers.values.any { it.link == VoiceLinkState.CONNECTING } -> "Connecting voice…"
        else -> "Waiting for the other player to turn on voice chat"
    }
}

object VoicePolicy {
    const val CAPABILITY = 1
    const val CAPABILITY_MESSAGE = "VOICE_CAP|$CAPABILITY"
    const val CONNECT_TIMEOUT_MS = 15_000L
    const val DISCONNECT_GRACE_MS = 4_000L
    const val STABLE_MS = 20_000L
    const val MAX_SIGNAL_BYTES = 32 * 1024

    /** Waits longer after every failure and never stops trying while both players want to talk. */
    fun retryDelayMs(attempt: Int) = (1_000L shl attempt.coerceIn(0, 4)).coerceAtMost(15_000L)

    fun capability(message: String): Int? = message.takeIf { it.startsWith("VOICE_CAP|") }?.substringAfter('|')?.toIntOrNull()?.takeIf { it >= 1 }

    /** The game always wins: voice gets cheaper as soon as the connection or the game's video struggles. */
    fun bitrateBps(gameConstrained: Boolean, lossPercent: Double?, rttMs: Double?): Int = when {
        gameConstrained || (rttMs ?: 0.0) > 350.0 -> 16_000
        (lossPercent ?: 0.0) > 3.0 || (rttMs ?: 0.0) > 200.0 -> 24_000
        else -> 32_000
    }

    fun useDeviceEcho(mode: EchoMode, deviceSupported: Boolean, deviceFailed: Boolean) = when (mode) {
        EchoMode.AUTO, EchoMode.DEVICE -> deviceSupported && !deviceFailed
        else -> false
    }

    /** The microphone is only open while somebody can hear it, or during a test the player started. */
    fun microphone(enabled: Boolean, muted: Boolean, deafened: Boolean, connected: Boolean, permitted: Boolean, inCall: Boolean): MicState = when {
        !enabled -> MicState.OFF
        !permitted -> MicState.DENIED
        muted || deafened -> MicState.MUTED
        inCall -> MicState.CALL
        !connected -> MicState.READY
        else -> MicState.LIVE
    }

    fun gate(mode: VoiceMode, held: Boolean) = when {
        mode == VoiceMode.OPEN_MIC -> 1
        held -> 0
        else -> 2
    }

    /** Buttons that would break menus or movement cannot be used for push-to-talk. */
    fun validTalkKey(keyCode: Int) = keyCode > 0 && keyCode !in setOf(3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 108, 111, 268, 269, 270, 271)

    fun volumeDb(volume: Float) = if (volume <= 0.001f) -100f else 20f * log10(volume)

    fun validSdp(sdp: String) = sdp.length in 16..MAX_SIGNAL_BYTES && sdp.startsWith("v=0") && sdp.contains("a=fingerprint:") &&
        sdp.contains("m=audio") && !sdp.contains("m=video") && !sdp.contains("m=application") && !sdp.contains('\u0000')

    const val PACKET_MS = 20
    /** How much network variation the receive buffer covers. Only for the voice engine; the game's sound keeps WebRTC's default. */
    const val BUFFER_TRIAL = ""

    /** Mono speech in short packets, repair data for lost packets, and almost no traffic during silence. */
    fun tuneOpus(original: String, packetMs: Int = PACKET_MS): String {
        val sdp = original.replace(Regex("a=(ptime|maxptime):[^\r\n]*\r?\n"), "")
        val payload = Regex("a=rtpmap:(\\d+) opus/48000", RegexOption.IGNORE_CASE).find(sdp)?.groupValues?.get(1) ?: return original
        val wanted = "minptime=10;useinbandfec=1;usedtx=1;stereo=0;sprop-stereo=0;maxaveragebitrate=32000"
        val line = Regex("a=fmtp:$payload [^\r\n]*")
        val format = "a=fmtp:$payload $wanted\r\na=ptime:$packetMs"
        return if (line.containsMatchIn(sdp)) line.replace(sdp, format)
        else sdp.replace(Regex("(a=rtpmap:$payload [^\r\n]*)"), "$1\r\n$format")
    }
}

/** What the two devices say to each other about voice, over their already encrypted game connection. */
sealed interface VoiceSignal {
    data class State(val ready: Boolean, val muted: Boolean, val deafened: Boolean) : VoiceSignal
    data class Offer(val epoch: Long, val sdp: String) : VoiceSignal
    data class Answer(val epoch: Long, val sdp: String) : VoiceSignal
    data class Ice(val epoch: Long, val mid: String?, val line: Int, val candidate: String) : VoiceSignal
    data class Restart(val epoch: Long) : VoiceSignal

    fun encode(): String = when (this) {
        is State -> "S|${bit(ready)}|${bit(muted)}|${bit(deafened)}"
        is Offer -> "O|$epoch|$sdp"
        is Answer -> "A|$epoch|$sdp"
        is Ice -> "I|$epoch|${mid.orEmpty()}|$line|$candidate"
        is Restart -> "R|$epoch"
    }

    companion object {
        private fun bit(value: Boolean) = if (value) 1 else 0

        /** Returns null for anything malformed or too large. Unknown messages from newer versions are ignored the same way. */
        fun decode(text: String): VoiceSignal? {
            if (text.length !in 3..VoicePolicy.MAX_SIGNAL_BYTES) return null
            val body = text.substring(2)
            fun split(count: Int) = body.split('|', limit = count).takeIf { it.size == count }
            return when (text.take(2)) {
                "S|" -> body.split('|').takeIf { it.size >= 3 && it.take(3).all { flag -> flag == "0" || flag == "1" } }
                    ?.let { State(it[0] == "1", it[1] == "1", it[2] == "1") }
                "O|" -> split(2)?.let { (epoch, sdp) -> epoch.toLongOrNull()?.takeIf { VoicePolicy.validSdp(sdp) }?.let { Offer(it, sdp) } }
                "A|" -> split(2)?.let { (epoch, sdp) -> epoch.toLongOrNull()?.takeIf { VoicePolicy.validSdp(sdp) }?.let { Answer(it, sdp) } }
                "I|" -> split(4)?.let { (epoch, mid, line, candidate) ->
                    val index = line.toIntOrNull() ?: return null
                    if (!SessionSecurityPolicy.validIce(candidate, mid, index)) null
                    else epoch.toLongOrNull()?.let { Ice(it, mid.ifEmpty { null }, index, candidate) }
                }
                "R|" -> body.toLongOrNull()?.let(::Restart)
                else -> null
            }
        }
    }
}

/** One attempt to connect voice to one player. All calls come from the voice thread. */
interface VoiceMedia {
    fun offer(epoch: Long)
    fun answer(epoch: Long, sdp: String)
    fun applyAnswer(epoch: Long, sdp: String)
    fun addIce(epoch: Long, ice: VoiceSignal.Ice)
    fun close()
}

enum class VoiceMediaState { CONNECTED, INTERRUPTED, FAILED }

/**
 * Keeps voice connected to one player. The host offers, the joiner answers. Every attempt has a higher number (epoch),
 * so late messages and callbacks from an older attempt can never touch the current one. A failure here only restarts
 * voice. The game connection does not know about it.
 */
class VoiceLink(
    private val offers: Boolean,
    private val send: (String) -> Unit,
    private val media: VoiceMedia,
    private val later: (Long, () -> Unit) -> Unit,
    private val changed: () -> Unit
) {
    var state = VoiceLinkState.WAITING; private set
    var remote = VoiceSignal.State(ready = false, muted = false, deafened = false); private set
    var epoch = 0L; private set
    private var local = VoiceSignal.State(ready = false, muted = false, deafened = false)
    private var failures = 0
    private var everConnected = false
    private var closed = false
    private var retryPlanned = false
    private var ticket = 0L // a scheduled step runs only if nothing newer was scheduled

    fun setLocal(next: VoiceSignal.State, announce: Boolean = false) {
        if (closed || (next == local && !announce)) return
        val started = next.ready && !local.ready
        local = next
        send(next.encode())
        if (!next.ready) stop() else if (started) begin()
    }

    fun onSignal(signal: VoiceSignal) {
        if (closed) return
        when (signal) {
            is VoiceSignal.State -> {
                val started = signal.ready && !remote.ready
                remote = signal
                if (!signal.ready) stop() else if (started) begin()
                changed()
            }
            is VoiceSignal.Offer -> if (!offers && local.ready && signal.epoch > epoch) {
                epoch = signal.epoch
                enter(if (everConnected) VoiceLinkState.RECONNECTING else VoiceLinkState.CONNECTING)
                media.answer(epoch, signal.sdp)
                watch()
            }
            is VoiceSignal.Answer -> if (offers && signal.epoch == epoch) media.applyAnswer(epoch, signal.sdp)
            is VoiceSignal.Ice -> if (signal.epoch == epoch) media.addIce(epoch, signal)
            is VoiceSignal.Restart -> if (offers && signal.epoch == epoch && state != VoiceLinkState.WAITING && !retryPlanned) failed()
        }
    }

    fun onMedia(from: Long, next: VoiceMediaState) {
        if (closed || from != epoch || state == VoiceLinkState.WAITING) return
        when (next) {
            VoiceMediaState.CONNECTED -> {
                everConnected = true
                enter(VoiceLinkState.CONNECTED)
                step(VoicePolicy.STABLE_MS) { failures = 0 }
            }
            VoiceMediaState.INTERRUPTED -> if (state == VoiceLinkState.CONNECTED) {
                enter(VoiceLinkState.RECONNECTING)
                step(VoicePolicy.DISCONNECT_GRACE_MS) { failed() }
            }
            VoiceMediaState.FAILED -> failed()
        }
    }

    fun close() { closed = true; ticket++; media.close(); state = VoiceLinkState.WAITING }

    private fun begin() {
        if (!local.ready || !remote.ready) return
        failures = 0
        retryPlanned = false
        everConnected = false
        enter(VoiceLinkState.CONNECTING)
        if (offers) attempt() else watch()
    }

    private fun attempt() {
        retryPlanned = false
        epoch++
        media.offer(epoch)
        watch()
    }

    /** No answer in time counts as a failure. */
    private fun watch() = step(VoicePolicy.CONNECT_TIMEOUT_MS) { failed() }

    private fun failed() {
        if (closed || !local.ready || !remote.ready) return
        media.close()
        enter(if (everConnected) VoiceLinkState.RECONNECTING else VoiceLinkState.CONNECTING)
        val wait = VoicePolicy.retryDelayMs(failures++)
        if (offers) { retryPlanned = true; step(wait) { attempt() } }
        else { send(VoiceSignal.Restart(epoch).encode()); step(wait + VoicePolicy.CONNECT_TIMEOUT_MS) { failed() } }
    }

    private fun stop() { ticket++; retryPlanned = false; media.close(); enter(VoiceLinkState.WAITING) }

    private fun step(delayMs: Long, action: () -> Unit) {
        val mine = ++ticket
        later(delayMs) { if (!closed && mine == ticket) action() }
    }

    private fun enter(next: VoiceLinkState) { if (state != next) { state = next; changed() } }
}
