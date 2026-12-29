package com.droidlink.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Voice chat for one device. The screens call it from the main thread. All work happens on its own thread, because
 * creating or closing a connection can take many milliseconds and the main thread handles controller buttons.
 * Nothing is created until a player turns voice chat on or tests the microphone.
 */
class VoiceChatManager(context: Context, private val onGameVolume: (Float) -> Unit = {}, private val onChange: (VoiceUi) -> Unit) {
    private inner class Peer(val id: Int, val offers: Boolean, private val send: (String) -> Boolean) : VoiceMedia {
        var media: VoiceEngine.PeerMedia? = null
        @Volatile var heardAt = 0L
        val link = VoiceLink(offers, { say(it) }, this, { delay, action -> handler.postDelayed({ guarded(action) }, delay) }, { peerChanged() })
        fun say(text: String) { if (!send(text)) Log.w(TAG, "VOICE_SIGNAL_NOT_SENT: peer=$id type=${text.take(1)}") }
        override fun offer(epoch: Long) { media?.offer(epoch) }
        override fun answer(epoch: Long, sdp: String) { media?.answer(epoch, sdp) }
        override fun applyAnswer(epoch: Long, sdp: String) { media?.applyAnswer(epoch, sdp) }
        override fun addIce(epoch: Long, ice: VoiceSignal.Ice) { media?.addIce(epoch, ice) }
        override fun close() { media?.close() }
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val thread = lazy { HandlerThread("DroidLinkVoice").also { it.start() } }
    private val handler by lazy { Handler(thread.value.looper) }
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val preferences = app.getSharedPreferences("droid_link_voice", Context.MODE_PRIVATE)
    private val microphone = VoiceMicrophone({ handler.post(it) }) { silenced -> guarded { busy = silenced; update() } }

    // Written on the main thread, read anywhere.
    @Volatile var settings = load(); private set
    @Volatile private var held = false
    @Volatile private var dsp: VoiceDsp? = null
    @Volatile private var gameVolumeDb = 0f
    @Volatile private var chosenGame = 1f
    @Volatile private var gameShare = 1f

    // Voice thread only.
    private val peers = sortedMapOf<Int, Peer>()
    private var engine: VoiceEngine? = null
    private var enabled = false
    private var muted = false
    private var deafened = false
    private var busy = false
    private var inCall = false
    private var deviceEchoFailed = false
    private var micError: MicState? = null
    private var micRetryAt = 0L
    private var gameConstrained = false
    private var headphones = false
    private var output = "Speaker"
    private var routesWatched = false
    private var meter = false
    private var silentSince = 0L
    private var ticks = 0
    private var testing = false
    private var ticking = false
    private var released = false
    private var tester: MicTest? = null
    private var published = VoiceUi()
    private val hostVolume = HostVolume(app).also { runCatching { it.restore() } } // after a crash
    private var talkedAt = 0L
    private var hosting = false
    private var linkedAt = -VoicePriority.DROP_GRACE_MS

    // ---- called by the screens -------------------------------------------------------------

    /** The connection to a player can carry voice signals. [offers] is true on the host. */
    fun attach(id: Int, offers: Boolean, send: (String) -> Boolean) = run {
        peers.remove(id)?.link?.close()
        val peer = Peer(id, offers, send)
        peers[id] = peer
        engine?.let { peer.media = media(it, peer) }
        peer.link.setLocal(localState(), announce = true)
        update()
    }

    fun signal(id: Int, text: String) = run {
        val peer = peers[id] ?: return@run
        val signal = VoiceSignal.decode(text)
        if (signal == null) Log.w(TAG, "VOICE_SIGNAL_REJECTED: peer=$id bytes=${text.length}") else peer.link.onSignal(signal)
    }

    fun detach(id: Int) { if (thread.isInitialized()) run { peers.remove(id)?.link?.close(); update() } }

    /** Only ever called because the player pressed the button for it. */
    fun enable() {
        VoiceChatService.start(app, this)
        run { if (!enabled) { enabled = true; muted = false; deafened = false; held = false; startEngine(); update() } }
    }

    fun disable(reason: String) {
        microphone.silent = true
        VoiceChatService.stop(app)
        if (thread.isInitialized()) run {
            if (enabled) Log.d(TAG, "VOICE_CHAT_OFF: $reason")
            enabled = false; muted = false; deafened = false; held = false; deviceEchoFailed = false
            stopEngine(); givePriority(); update()
        }
    }

    /** The game session ended for good: no player, no microphone, no leftovers. */
    fun endSession(reason: String) {
        if (!thread.isInitialized()) return
        disable(reason)
        run { peers.values.forEach { it.link.close() }; peers.clear(); update() }
    }

    fun setMuted(value: Boolean) { microphone.silent = value; run { muted = value; if (!value) deafened = false; announce(); update() } }
    fun setDeafened(value: Boolean) { if (value) microphone.silent = true; run { deafened = value; microphone.silent = value || muted; applyOutput(); announce(); update() } }
    fun toggleMuted() = run { val next = !(muted || deafened); muted = next; if (!next) deafened = false; microphone.silent = next; applyOutput(); announce(); update() }

    fun talk(down: Boolean) {
        if (held == down) return
        held = down
        if (dsp != null) run { configure(); update() }
    }

    fun change(next: VoiceSettings) {
        val before = settings
        val clean = next.normalized()
        if (clean == before) return
        settings = clean
        save(clean)
        if (!thread.isInitialized()) return
        run {
            if (clean.mode != before.mode) held = false
            if (enabled && (clean.echo != before.echo || clean.bluetoothMic != before.bluetoothMic)) { deviceEchoFailed = false; restartEngine() }
            configure(); givePriority(); applyOutput(); update()
        }
    }

    /** A controller button of this device changed. Cheap enough for every press. */
    fun buttonPressed() { dsp?.button() }
    /** Loudness of the game as this device plays it. Called on audio threads. */
    fun gamePlaying(levelDb: Float) { dsp?.playing(levelDb + gameVolumeDb) }
    /** The volume the player chose. Voice priority takes its share off this. Main thread. */
    fun setGameVolume(volume: Float) { chosenGame = volume; applyGameVolume() }
    private fun applyGameVolume() { val now = chosenGame * gameShare; gameVolumeDb = VoicePolicy.volumeDb(now); onGameVolume(now) }
    fun gameQuality(constrained: Boolean) { if (thread.isInitialized()) run { gameConstrained = constrained } }
    /** Level updates cost redraws, so they run only while the voice panel is visible. */
    fun showMeter(show: Boolean) { if (show || thread.isInitialized()) run { meter = show; if (!show) stopTest(); schedule(); update() } }
    fun startTest(echoCheck: Boolean) = run { beginTest(echoCheck) }
    fun endTest() { if (thread.isInitialized()) run { stopTest(); update() } }

    fun release() {
        VoiceChatService.stop(app)
        if (!thread.isInitialized()) return
        microphone.silent = true
        run {
            enabled = false
            stopTest(); stopEngine(); givePriority()
            released = true
            peers.values.forEach { it.link.close() }; peers.clear()
            if (routesWatched) audio.unregisterAudioDeviceCallback(routes)
            handler.removeCallbacksAndMessages(null)
            thread.value.quitSafely()
        }
    }

    // ---- voice thread ----------------------------------------------------------------------

    private fun run(action: () -> Unit) { handler.post { guarded(action) } }

    /** A voice problem must never take the game down with it. */
    private fun guarded(action: () -> Unit) {
        if (released) return
        try { action() } catch (error: Exception) {
            Log.e(TAG, "VOICE_ERROR_CONTAINED", error)
            micError = MicState.FAILED
            runCatching { microphone.close() }
        }
    }

    private fun localState() = VoiceSignal.State(enabled && engine != null, muted, deafened)
    private fun announce() { peers.values.forEach { it.link.setLocal(localState()) } }

    private fun media(engine: VoiceEngine, peer: Peer) = engine.media({ peer.link.takeIf { peers[peer.id] === peer } }, peer::say) { level ->
        if (level > -48f) peer.heardAt = SystemClock.elapsedRealtime()
        dsp?.playing(level + VoicePolicy.volumeDb(settings.volume))
    }

    private fun startEngine() {
        if (engine != null) return
        stopTest()
        watchRoutes()
        val processor = try { VoiceDsp() } catch (error: Throwable) { Log.e(TAG, "VOICE_DSP_UNAVAILABLE", error); null }
        dsp = processor
        val device = VoicePolicy.useDeviceEcho(settings.echo, AcousticEchoCanceler.isAvailable(), deviceEchoFailed)
        val created = VoiceEngine(app, microphone, processor, softwareEcho = !device && settings.echo != EchoMode.OFF) { action -> run(action) }
        engine = created
        peers.values.forEach { it.media = media(created, it) }
        configure(); applyOutput(); announce(); schedule()
    }

    private fun stopEngine() {
        peers.values.forEach { it.link.setLocal(VoiceSignal.State(ready = false, muted, deafened)); it.media?.close(); it.media = null }
        closeMicrophone()
        val old = dsp
        dsp = null
        engine?.dispose()
        engine = null
        old?.release()
        micError = null; busy = false
    }

    private fun restartEngine() { stopEngine(); startEngine() }

    private fun configure() { dsp?.configure(settings, held, guard = !headphones) }
    private fun applyOutput() {
        peers.values.forEach { it.media?.setOutput(settings.volume * hostVolume.boost, audible = !deafened) }
    }
    /** Host: lowers this device's media volume once. Joiner: moves the game's own volume a step closer to where it belongs. */
    private fun givePriority() {
        val now = SystemClock.elapsedRealtime()
        if (connected()) linkedAt = now
        // Stays through short drops, so the game does not jump up and down on a bad connection.
        val active = enabled && settings.priority && now - linkedAt < VoicePriority.DROP_GRACE_MS
        if (peers.isNotEmpty()) hosting = peers.values.any { it.offers }
        val before = hostVolume.boost
        runCatching { if (active && hosting) hostVolume.lower() else if (!active) hostVolume.restore() }
            .onFailure { Log.w(TAG, "VOICE_PRIORITY_UNAVAILABLE: ${it.message}") } // some Do Not Disturb modes refuse volume changes
        if (hostVolume.boost != before) applyOutput()
        if (published.speaking || published.peers.values.any { it.speaking }) talkedAt = now
        val target = VoicePriority.gameShare(active && !hosting, connected = true, talking = now - talkedAt < VoicePriority.HOLD_MS)
        val next = if (enabled) VoicePriority.step(gameShare, target) else 1f
        if (next != gameShare) { gameShare = next; main.post { applyGameVolume() } }
    }

    private fun peerChanged() { applyOutput(); update() }

    private fun connected() = peers.values.any { it.link.state == VoiceLinkState.CONNECTED }
    private fun permitted() = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Brings the microphone in line with what the player chose and what the session needs. */
    private fun updateMicrophone(): MicState {
        if (testing) return if (enabled) MicState.READY else MicState.OFF
        val wanted = VoicePolicy.microphone(enabled && engine != null, muted, deafened, connected(), permitted(), inCall)
        if (wanted != MicState.LIVE) { closeMicrophone(); micError = null; return wanted }
        microphone.silent = false
        if (microphone.isOpen && microphone.failed) { closeMicrophone(); micError = MicState.FAILED; micRetryAt = SystemClock.elapsedRealtime() + 2_000L }
        if (!microphone.isOpen) {
            if (micError != null && SystemClock.elapsedRealtime() < micRetryAt) return micError!!
            val current = engine ?: return MicState.OFF
            val device = !current.softwareEcho && settings.echo != EchoMode.OFF
            try {
                val active = microphone.open(device, bluetoothMicrophone())
                micError = null; silentSince = 0L
                if (device && !active) {
                    // The device promised an echo canceller but did not deliver. Use WebRTC's instead, once.
                    Log.w(TAG, "VOICE_DEVICE_ECHO_REFUSED: switching to software")
                    deviceEchoFailed = true
                    handler.post { guarded { if (enabled) { restartEngine(); update() } } }
                }
            } catch (error: Exception) {
                Log.w(TAG, "VOICE_MIC_OPEN_FAILED: ${error.message}")
                micError = MicState.BUSY
                micRetryAt = SystemClock.elapsedRealtime() + 3_000L
                return MicState.BUSY
            }
        }
        if (busy) return MicState.BUSY
        val now = SystemClock.elapsedRealtime()
        // A working microphone always has some noise. Exact silence means Android is blocking it.
        val exactSilence = (dsp?.levels()?.takeIf { it.frames > 100 }?.inputDb ?: 0f) <= -99f
        silentSince = if (!exactSilence) 0L else if (silentSince == 0L) now else silentSince
        return if (silentSince != 0L && now - silentSince > 5_000L) MicState.BLOCKED else MicState.LIVE
    }

    private fun closeMicrophone() {
        busy = false; silentSince = 0L
        if (!microphone.isOpen) return
        microphone.close()
        if (Build.VERSION.SDK_INT >= 31 && settings.bluetoothMic) audio.clearCommunicationDevice()
    }

    /** Off by default: a Bluetooth headset that also records switches the game's sound to phone quality. */
    private fun bluetoothMicrophone(): AudioDeviceInfo? {
        if (!settings.bluetoothMic || Build.VERSION.SDK_INT < 31) return null
        val types = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
        val headset = audio.availableCommunicationDevices.firstOrNull { it.type in types } ?: return null
        if (!audio.setCommunicationDevice(headset)) return null
        return audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == headset.type }
    }

    private val routes = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = guarded { readRoute() }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = guarded { readRoute() }
    }

    private fun watchRoutes() {
        if (!routesWatched) { routesWatched = true; audio.registerAudioDeviceCallback(routes, handler) }
        readRoute()
    }

    private fun readRoute() {
        val types = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        val wired = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
        val now = types.any { it in wired } || AudioDeviceInfo.TYPE_BLE_HEADSET in types
        output = when {
            now -> if (types.any { it in wired }) "Headphones" else "Bluetooth headset"
            // Android does not say whether this is a headset or a loudspeaker, so echo protection stays on.
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in types -> "Bluetooth"
            else -> "Speaker"
        }
        if (now != headphones) { headphones = now; dsp?.reset(); configure() }
        update()
    }

    private val ticker = Runnable { guarded { ticking = false; tick(); schedule() } }
    private fun schedule() {
        if (ticking || !(enabled || meter)) return
        ticking = true
        handler.postDelayed(ticker, TICK_MS)
    }

    private fun tick() {
        ticks++
        if (ticks % 5 == 0) {
            val mode = audio.mode
            inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
        }
        if (ticks % 30 == 0) peers.values.forEach { peer ->
            peer.media?.let { it.refreshStats(); it.setBitrate(VoicePolicy.bitrateBps(gameConstrained, it.lossPercent, it.rttMs)) }
        }
        givePriority()
        if (ticks % 300 == 0) dsp?.levels()?.let { // Levels only. Sound is never logged or stored.
            Log.d(TAG, "VOICE_HEALTH: mic=${published.mic} inputDb=${it.inputDb} couplingDb=${it.couplingDb} frames=${it.frames} processing=${dsp?.working} rttMs=${published.rttMs} bufferMs=${peers.values.map { p -> p.media?.bufferMs?.toInt() }} concealed=${peers.values.map { p -> p.media?.concealedPercent }} peers=${peers.mapValues { p -> p.value.link.state }}")
        }
        update()
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val mic = updateMicrophone()
        val levels = (tester?.dsp ?: dsp)?.levels()
        val software = engine?.softwareEcho
        val next = VoiceUi(
            enabled = enabled, muted = muted, deafened = deafened, talking = held, mic = mic,
            peers = peers.mapValues { (_, peer) ->
                VoicePeerUi(peer.link.state, peer.link.remote.ready, peer.link.remote.muted, peer.link.remote.deafened,
                    peer.link.state == VoiceLinkState.CONNECTED && now - peer.heardAt < 350L)
            },
            speaking = mic == MicState.LIVE && levels?.open == true,
            echoControl = when { software == null -> if (settings.echo == EchoMode.OFF) "Off" else "Starts with voice chat"; software -> "DroidLink software"; settings.echo == EchoMode.OFF -> "Off"; else -> "Built into this device" },
            output = output,
            loudEcho = mic == MicState.LIVE && !headphones && (levels?.couplingDb ?: -100f) > -12f,
            rttMs = peers.values.mapNotNull { it.media?.rttMs }.maxOrNull()?.toInt(),
            // Shown only in the panel, and refreshed every three seconds.
            bufferMs = if (meter) peers.values.mapNotNull { it.media?.bufferMs }.maxOrNull()?.toInt() else null,
            concealedPercent = if (meter) peers.values.mapNotNull { it.media?.concealedPercent }.maxOrNull()?.toFloat() else null,
            testing = tester != null,
            inputDb = if (meter && levels != null && (mic == MicState.LIVE || tester != null)) levels.inputDb else -100f,
            gateOpen = meter && levels?.open == true,
            echoCheck = tester?.result ?: published.echoCheck
        )
        if (next != published) { published = next; main.post { onChange(next) } }
    }

    // ---- microphone test -------------------------------------------------------------------

    private fun beginTest(echoCheck: Boolean) {
        stopTest()
        published = published.copy(echoCheck = "")
        if (!permitted()) return update()
        watchRoutes()
        closeMicrophone()
        // During a session the test borrows the microphone for a moment. The other player hears nothing meanwhile.
        testing = true
        val device = VoicePolicy.useDeviceEcho(settings.echo, AcousticEchoCanceler.isAvailable(), deviceEchoFailed)
        tester = MicTest(device, echoCheck).also { it.start() }
        schedule(); update()
    }

    private fun stopTest() {
        val current = tester ?: return
        if (current.result.isNotEmpty()) published = published.copy(echoCheck = current.result)
        tester = null; testing = false
        current.running = false
        current.join(1_000L)
    }

    /** Shows the player's own level, and can play a short noise to find out how much of it the microphone picks up. */
    private inner class MicTest(private val deviceEcho: Boolean, private val echoCheck: Boolean) : Thread("DroidLinkMicTest") {
        @Volatile var running = true
        @Volatile var result = if (echoCheck) "Checking. Stay quiet for a moment…" else ""
        val dsp = VoiceDsp().also { it.configure(settings, held = true, guard = false) }

        override fun run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val mic = VoiceMicrophone({ it.run() }, {})
            val pcm = ByteBuffer.allocateDirect(VoiceDsp.FRAME * 2).order(ByteOrder.nativeOrder())
            val samples = ByteBuffer.allocateDirect(VoiceDsp.FRAME * 4).order(ByteOrder.nativeOrder())
            var noise: AudioTrack? = null
            try {
                val active = mic.open(deviceEcho, null)
                val quiet = mutableListOf<Float>(); val loud = mutableListOf<Float>()
                var frame = 0
                while (running && frame < MAX_TEST_FRAMES && mic.read(pcm, VoiceDsp.FRAME * 2)) {
                    val shorts = pcm.asShortBuffer(); val floats = samples.asFloatBuffer()
                    for (i in 0 until VoiceDsp.FRAME) floats.put(i, shorts.get(i).toFloat())
                    val level = VoiceDsp.level16(pcm, VoiceDsp.FRAME)
                    dsp.processFrame(samples)
                    if (echoCheck) {
                        if (frame in 50 until 120) quiet += level
                        if (frame == 120) noise = playNoise()
                        // The first second lets the device's echo canceller adjust.
                        if (frame in 230 until 330) loud += level
                        if (frame == 340) { result = VoiceEchoCheck.describe(median(quiet), median(loud), active); break }
                    }
                    frame++
                }
            } catch (error: Exception) {
                Log.w(TAG, "VOICE_TEST_FAILED: ${error.message}")
                result = "The microphone could not be opened. Close other apps that use it."
            } finally {
                runCatching { noise?.stop(); noise?.release() }
                mic.close()
                this@VoiceChatManager.run { if (tester === this) { stopTest(); update() }; dsp.release() }
            }
        }

        private fun median(values: List<Float>) = values.sorted().getOrElse(values.size / 2) { -100f }

        private fun playNoise(): AudioTrack {
            val random = java.util.Random(1); var low = 0f
            val sound = ShortArray(VoiceDsp.RATE * 5 / 2) { i ->
                low += 0.25f * (random.nextGaussian().toFloat() - low)
                val wave = if (i / 4_800 % 3 == 2) 0.15f else 1f // rises and falls like speech
                (low * wave * 6_000f).toInt().coerceIn(-32_000, 32_000).toShort()
            }
            return AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(VoiceDsp.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 2).build()
                .also { it.write(sound, 0, sound.size); it.play() }
        }
    }

    // ---- settings --------------------------------------------------------------------------

    private inline fun <reified T : Enum<T>> stored(key: String, fallback: T) = enumValues<T>().firstOrNull { it.name == preferences.getString(key, null) } ?: fallback
    private fun load() = VoiceSettings().let { d ->
        VoiceSettings(stored("mode", d.mode), preferences.getInt("sensitivity", d.sensitivity), stored("noise", d.noise), stored("echo", d.echo),
            preferences.getBoolean("auto_gain", d.autoGain), preferences.getFloat("volume", d.volume), preferences.getInt("talk_key", d.pushToTalkKey),
            preferences.getBoolean("bluetooth_mic", d.bluetoothMic), preferences.getBoolean("floating_button", d.floatingButton),
            preferences.getBoolean("priority", d.priority)).normalized()
    }
    // Whether voice chat is on or muted is never saved. It always starts off.
    private fun save(s: VoiceSettings) = preferences.edit().putString("mode", s.mode.name).putInt("sensitivity", s.sensitivity)
        .putString("noise", s.noise.name).putString("echo", s.echo.name).putBoolean("auto_gain", s.autoGain).putFloat("volume", s.volume)
        .putInt("talk_key", s.pushToTalkKey).putBoolean("bluetooth_mic", s.bluetoothMic).putBoolean("floating_button", s.floatingButton)
        .putBoolean("priority", s.priority).apply()

    companion object {
        private const val TAG = "DroidLink"
        private const val TICK_MS = 100L
        private const val MAX_TEST_FRAMES = 100 * 60
    }
}

object VoiceEchoCheck {
    /** Compares the microphone's level in silence and while the device plays noise. Both in dBFS. */
    fun describe(quietDb: Float, playingDb: Float, deviceEcho: Boolean): String {
        val added = playingDb - quietDb
        return when {
            playingDb < -58f || added < 6f -> "Good. This device's speaker is barely heard by the microphone."
            playingDb < -42f -> "Fair. Some speaker sound reaches the microphone. DroidLink filters most of it."
            else -> "Strong echo. Lower the volume or use headphones, or the other player may be cut off while the game is loud."
        } + if (deviceEcho) "" else " (Measured without echo control, which starts with the call.)"
    }
}
