package com.droidlink.app

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import android.util.Log
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer

/**
 * WebRTC for voice only: its own threads, sound output, microphone feed and connections. The game's WebRTC factory,
 * its stereo sound and its data channels are not touched, so voice can fail or restart without the game noticing.
 * Everything here runs on the voice thread, except the audio callbacks.
 */
class VoiceEngine(
    context: Context,
    private val microphone: VoiceInput,
    private val dsp: VoiceDsp?,
    val softwareEcho: Boolean,
    private val post: (() -> Unit) -> Unit
) {
    private val app = context.applicationContext
    private val adm: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val track: AudioTrack
    private var closed = false

    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app)
            .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS).createInitializationOptions())
        adm = JavaAudioDeviceModule.builder(app)
            .setSampleRate(VoiceDsp.RATE).setInputSampleRate(VoiceDsp.RATE).setOutputSampleRate(VoiceDsp.RATE)
            .setUseStereoInput(false).setUseStereoOutput(false).setUseLowLatency(true)
            // GAME keeps Bluetooth and speakers in full-quality stereo mode. Call modes would turn the game's sound to mono.
            // No app may capture this output, so screen sharing cannot send a player's voice back to them.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).setFlags(AudioAttributes.FLAG_LOW_LATENCY)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build())
            .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .setAudioBufferCallback { buffer, _, _, _, _, time -> fill(buffer); time }
            .createAudioDeviceModule().also {
                // Same switch the game audio uses: WebRTC asks our callback for sound and never opens the microphone itself.
                val input = it.javaClass.getField("audioInput").get(it)
                input.javaClass.getDeclaredMethod("setUseAudioRecord", Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(input, false)
                it.setMicrophoneMute(false)
            }
        val builder = PeerConnectionFactory.builder().setAudioDeviceModule(adm).setFieldTrials(bufferTrial)
        if (dsp != null) builder.setAudioProcessingFactory(processing(dsp))
        factory = builder.createPeerConnectionFactory()
        source = factory.createAudioSource(MediaConstraints().apply {
            fun set(name: String, value: Boolean) { mandatory.add(MediaConstraints.KeyValuePair(name, value.toString())) }
            set("googEchoCancellation", softwareEcho)
            set("googHighpassFilter", true)
            set("googNoiseSuppression", false) // VoiceDsp does both
            set("googAutoGainControl", false)
        })
        track = factory.createAudioTrack("DROIDLINK_VOICE", source)
        Log.d(TAG, "VOICE_ENGINE_STARTED: softwareEcho=$softwareEcho processing=${dsp != null}")
    }

    private fun fill(buffer: ByteBuffer) {
        buffer.clear()
        val wanted = buffer.capacity()
        if (!microphone.read(buffer, wanted)) {
            buffer.clear()
            repeat(wanted) { buffer.put(0) }
            try { Thread.sleep(10) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        buffer.rewind()
    }

    fun media(link: () -> VoiceLink?, send: (String) -> Unit, onRemote: (Float) -> Unit): PeerMedia = PeerMedia(link, send, onRemote)

    fun dispose() {
        if (closed) return
        closed = true
        runCatching { track.dispose() }
        runCatching { source.dispose() }
        runCatching { factory.dispose() }
        runCatching { adm.release() }
        dsp?.let { runCatching { processing.setCapturePostProcessing(idle) } }
        Log.d(TAG, "VOICE_ENGINE_STOPPED")
    }

    /** The voice connection to one player. */
    inner class PeerMedia(private val link: () -> VoiceLink?, private val send: (String) -> Unit, private val onRemote: (Float) -> Unit) : VoiceMedia {
        private var peer: PeerConnection? = null
        private var sender: RtpSender? = null
        private var remote: AudioTrack? = null
        private var current = 0L
        private var described = false
        private val waitingIce = mutableListOf<IceCandidate>()
        private var bitrate = 32_000
        private var volume = 1.0
        private var audible = true
        var rttMs: Double? = null; private set
        var lossPercent: Double? = null; private set
        /** How long received sound waits to smooth out the network. */
        var bufferMs: Double? = null; private set
        private var lastBuffer = 0.0
        private var lastEmitted = 0.0
        /** Share of received sound that had to be made up because it was late or lost. */
        var concealedPercent: Double? = null; private set
        private var lastLost = 0L
        private var lastReceived = 0L
        private val sink = object : AudioTrackSink {
            override fun onData(audio: ByteBuffer, bits: Int, rate: Int, channels: Int, frames: Int, time: Long) {
                onRemote(if (bits == 16) VoiceDsp.level16(audio, frames * channels) else -100f)
            }
        }

        override fun offer(epoch: Long) = open(epoch) { pc ->
            addMicrophone(pc)
            describe(epoch, pc, offer = true)
        }

        override fun answer(epoch: Long, sdp: String) = open(epoch) { pc ->
            pc.setRemoteDescription(observer(epoch) {
                described = true
                waitingIce.forEach(pc::addIceCandidate); waitingIce.clear()
                addMicrophone(pc)
                describe(epoch, pc, offer = false)
            }, SessionDescription(SessionDescription.Type.OFFER, sdp))
        }

        override fun applyAnswer(epoch: Long, sdp: String) {
            val pc = peer?.takeIf { epoch == current && !described } ?: return
            pc.setRemoteDescription(observer(epoch) {
                described = true
                waitingIce.forEach(pc::addIceCandidate); waitingIce.clear()
            }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
        }

        override fun addIce(epoch: Long, ice: VoiceSignal.Ice) {
            if (epoch != current) return
            val candidate = IceCandidate(ice.mid, ice.line, ice.candidate)
            val pc = peer
            if (pc != null && described) pc.addIceCandidate(candidate)
            else if (waitingIce.size < SessionSecurityPolicy.MAX_PENDING_ICE) waitingIce += candidate
        }

        override fun close() {
            current = 0L; described = false; waitingIce.clear(); sender = null; rttMs = null; lossPercent = null; lastLost = 0; lastReceived = 0; bufferMs = null; lastBuffer = 0.0; lastEmitted = 0.0
            remote?.let { runCatching { it.removeSink(sink) } }
            remote = null
            peer?.let { pc -> peer = null; runCatching { pc.close() }; runCatching { pc.dispose() } }
        }

        fun setOutput(volume: Float, audible: Boolean) {
            this.volume = volume.toDouble(); this.audible = audible
            remote?.let { it.setVolume(this.volume); it.setEnabled(audible) }
        }

        fun setBitrate(bps: Int) { if (bps != bitrate) { bitrate = bps; applyBitrate() } }

        fun refreshStats() {
            val pc = peer ?: return
            val epoch = current
            pc.getStats { report -> post { if (epoch == current && epoch != 0L) read(report) } }
        }

        private fun read(report: RTCStatsReport) {
            var received = 0L; var lost = 0L
            report.statsMap.values.forEach { stat ->
                val m = stat.members
                if (stat.type == "inbound-rtp" && m["kind"] == "audio") {
                    received += (m["packetsReceived"] as? Number)?.toLong() ?: 0L
                    lost += (m["packetsLost"] as? Number)?.toLong() ?: 0L
                    val buffered = (m["jitterBufferDelay"] as? Number)?.toDouble() ?: 0.0
                    val emitted = (m["jitterBufferEmittedCount"] as? Number)?.toDouble() ?: 0.0
                    if (emitted > lastEmitted) bufferMs = (buffered - lastBuffer) * 1_000 / (emitted - lastEmitted)
                    lastBuffer = buffered; lastEmitted = emitted
                    val samples = (m["totalSamplesReceived"] as? Number)?.toDouble() ?: 0.0
                    val made = ((m["concealedSamples"] as? Number)?.toDouble() ?: 0.0) - ((m["silentConcealedSamples"] as? Number)?.toDouble() ?: 0.0)
                    if (samples > 0) concealedPercent = made * 100 / samples
                }
                if (stat.type == "candidate-pair" && m["nominated"] == true && m["state"] == "succeeded")
                    rttMs = (m["currentRoundTripTime"] as? Number)?.toDouble()?.times(1_000.0) ?: rttMs
            }
            val newLost = (lost - lastLost).coerceAtLeast(0); val total = newLost + (received - lastReceived).coerceAtLeast(0)
            // Silence sends almost no packets, too few to judge the connection.
            lossPercent = if (total >= 50) newLost * 100.0 / total else null
            lastLost = lost; lastReceived = received
        }

        private fun open(epoch: Long, ready: (PeerConnection) -> Unit) {
            close()
            current = epoch
            IceServers.get { servers -> post {
                if (closed || epoch != current || peer != null) return@post
                val config = PeerConnection.RTCConfiguration(servers).apply {
                    bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                    rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                    audioJitterBufferMaxPackets = 50
                    audioJitterBufferFastAccelerate = true
                }
                val pc = factory.createPeerConnection(config, events(epoch))
                if (pc == null) { link()?.onMedia(epoch, VoiceMediaState.FAILED); return@post }
                peer = pc
                ready(pc)
            } }
        }

        private fun addMicrophone(pc: PeerConnection) { sender = pc.addTrack(track, listOf("DROIDLINK_VOICE_STREAM")); applyBitrate() }

        private fun applyBitrate() {
            val target = sender ?: return
            runCatching {
                val parameters = target.parameters
                parameters.encodings.forEach { it.maxBitrateBps = bitrate }
                target.parameters = parameters
            }
        }

        private fun describe(epoch: Long, pc: PeerConnection, offer: Boolean) {
            val done = object : SdpObserver {
                override fun onCreateSuccess(created: SessionDescription?) { post {
                    if (epoch != current || created == null) return@post
                    val tuned = SessionDescription(created.type, VoicePolicy.tuneOpus(created.description))
                    pc.setLocalDescription(observer(epoch) {
                        send((if (offer) VoiceSignal.Offer(epoch, tuned.description) else VoiceSignal.Answer(epoch, tuned.description)).encode())
                        applyBitrate()
                    }, tuned)
                } }
                override fun onCreateFailure(error: String?) = fail(epoch, error)
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String?) = Unit
            }
            if (offer) pc.createOffer(done, MediaConstraints()) else pc.createAnswer(done, MediaConstraints())
        }

        private fun observer(epoch: Long, success: () -> Unit) = object : SdpObserver {
            override fun onSetSuccess() { post { if (epoch == current) success() } }
            override fun onSetFailure(error: String?) = fail(epoch, error)
            override fun onCreateSuccess(created: SessionDescription?) = Unit
            override fun onCreateFailure(error: String?) = Unit
        }

        private fun fail(epoch: Long, error: String?) {
            Log.w(TAG, "VOICE_NEGOTIATION_FAILED: epoch=$epoch error=$error")
            post { if (epoch == current) link()?.onMedia(epoch, VoiceMediaState.FAILED) }
        }

        private fun events(epoch: Long) = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                post { if (epoch == current) send(VoiceSignal.Ice(epoch, candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp).encode()) }
            }
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {
                Log.d(TAG, "VOICE_PEER_STATE: epoch=$epoch state=$state at=${SystemClock.elapsedRealtime()}")
                val next = when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED -> VoiceMediaState.CONNECTED
                    PeerConnection.PeerConnectionState.DISCONNECTED -> VoiceMediaState.INTERRUPTED
                    PeerConnection.PeerConnectionState.FAILED -> VoiceMediaState.FAILED
                    else -> return
                }
                post { if (epoch == current) link()?.onMedia(epoch, next) }
            }
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val added = receiver?.track() as? AudioTrack ?: return
                post {
                    if (epoch != current || remote != null) return@post
                    remote = added
                    added.setVolume(volume); added.setEnabled(audible); added.addSink(sink)
                }
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit // Voice connections carry sound only.
            override fun onRenegotiationNeeded() = Unit
        }
    }

    /** Relay details are valid for hours. Reusing them for a few minutes keeps reconnects quick. */
    private object IceServers {
        private var servers: List<PeerConnection.IceServer>? = null
        private var at = 0L
        fun get(use: (List<PeerConnection.IceServer>) -> Unit) {
            synchronized(this) { servers?.takeIf { SystemClock.elapsedRealtime() - at < 10 * 60_000L } }?.let { return use(it) }
            TurnServerManager.fetchIceServers { result ->
                result.getOrNull()?.let { synchronized(this) { servers = it; at = SystemClock.elapsedRealtime() } }
                use(result.getOrElse { listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()) })
            }
        }
    }

    companion object {
        private const val TAG = "DroidLink"
        /** Tests compare other values. */
        @Volatile internal var bufferTrial = VoicePolicy.BUFFER_TRIAL
        // WebRTC keeps one external processing object per app process. It is created with the first voice chat, reused,
        // and never given to the game's factory: it would reduce the game's stereo sound to mono.
        private val processing by lazy { ExternalAudioProcessingFactory() }
        private val idle = object : ExternalAudioProcessingFactory.AudioProcessing {
            override fun initialize(sampleRateHz: Int, numChannels: Int) = Unit
            override fun reset(newRate: Int) = Unit
            override fun process(numBands: Int, numFrames: Int, buffer: ByteBuffer) = Unit
        }
        private fun processing(dsp: VoiceDsp) = processing.also { it.setCapturePostProcessing(dsp); it.setBypassFlagForCapturePost(false) }
    }
}
