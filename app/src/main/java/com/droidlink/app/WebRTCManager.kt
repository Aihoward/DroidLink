package com.droidlink.app

import android.content.Context
import android.content.Intent
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import org.webrtc.*
import java.nio.ByteBuffer

data class SharedHostMedia(
    val videoTrack: VideoTrack,
    val audioTrack: AudioTrack?,
    val profile: String,
    val fps: Int
)

data class SharedWebRtcResources(val factory: PeerConnectionFactory)

class WebRtcManager(private val context: Context) {
    companion object {
        private const val TAG = "DroidLink"
        private const val CONTROL_CHANNEL = "droidlink-controls"
        private const val AXIS_CHANNEL = "droidlink-axes"
        private const val VOICE_CHANNEL = "droidlink-voice"
        private const val VIDEO_STREAM_ID = "DROIDLINK_VIDEO_STREAM"
        private const val AUDIO_STREAM_ID = "DROIDLINK_AUDIO_STREAM"
    }

    var onControlMessageReceived: ((String) -> Unit)? = null
    var onConnectionStateChanged: ((PeerConnection.PeerConnectionState) -> Unit)? = null
    var onRemoteVideoTrack: ((VideoTrack) -> Unit)? = null
    var onIceCandidateReady: ((IceCandidate) -> Unit)? = null
    var onDiagnostics: ((BetaDiagnostics) -> Unit)? = null
    var onAudioStatus: ((String) -> Unit)? = null
    var onScreenCaptureStopped: (() -> Unit)? = null
    var onDataChannelStateChanged: ((String, DataChannel.State) -> Unit)? = null
    var onIceGatheringStateChanged: ((PeerConnection.IceGatheringState) -> Unit)? = null
    /** Voice chat setup messages. They have their own channel, so they can never hold up a controller button. */
    var onVoiceSignal: ((String) -> Unit)? = null
    var onVoiceChannel: ((Boolean) -> Unit)? = null

    private val lock = Any()
    private val eglBase = EglBase.create()
    private val audioStreaming = AudioStreamingManager(context)
    private var audioDeviceModule: org.webrtc.audio.JavaAudioDeviceModule? = null
    private var factory: PeerConnectionFactory? = null
    private var ownsFactory = true
    @Volatile private var peer: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var axisDataChannel: DataChannel? = null
    @Volatile private var voiceChannel: DataChannel? = null
    private val voiceUse = java.util.concurrent.locks.ReentrantLock()
    private var ownsControllerChannels = false
    private var lastChannelRecoveryMs = 0L
    private var controlSendFailures = 0L
    private var axisSendFailures = 0L
    private var controlDispatchFailures = 0L
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var screenSource: VideoSource? = null
    private var screenTrack: VideoTrack? = null
    private var videoSender: RtpSender? = null
    private var adaptiveProfile = "Auto"
    private var baseCaptureWidth = 1280
    private var baseCaptureHeight = 720
    private var baseCaptureFps = 60
    private var adaptationLevel = 0
    private var lastAdaptationMs = 0L
    private var constrainedVideoSamples = 0
    private var severeVideoSamples = 0
    private var healthyVideoSamples = 0
    private var configuredVideoMaxBitrateBps = 0
    private var videoAdaptationReason = "Full quality"
    private var degradationPreferenceName = "Unavailable"
    private val linkGuard = HostLinkGuard()
    private var linkBytes = 0L
    private var linkBytesAtMs = 0L
    private var lastPacketsLost = 0L
    private var lastVideoPackets = 0L
    private var lastFramesDropped = 0L
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteGameAudioTrack: AudioTrack? = null
    @Volatile private var gameLevelListener: ((Float) -> Unit)? = null
    private var gameLevelSink: AudioTrackSink? = null
    @Volatile private var gameAudioVolume = 1f
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var statsThread: HandlerThread? = null
    @Volatile private var statsHandler: Handler? = null
    private var lastStatsTimestampMs = 0L
    private var lastBytesSent = 0L
    private var lastBytesReceived = 0L
    private var lastFramesDecoded = 0L
    private var lastFramesEncoded = 0L
    private var lastFramesCaptured = 0L
    private var lastFramesReceived = 0L
    private var lastFramesRendered = 0L
    private var lastTotalCaptureDelaySeconds = 0.0
    private var lastTotalEncodeTimeSeconds = 0.0
    private var lastTotalDecodeTimeSeconds = 0.0
    private var lastJitterBufferDelaySeconds = 0.0
    private var lastJitterBufferTargetDelaySeconds = 0.0
    private var lastJitterBufferMinimumDelaySeconds = 0.0
    private var lastJitterBufferEmittedCount = 0L
    private var lastJitterBufferIntervalMs: Double? = null
    private var observedJitterBufferMinMs: Double? = null
    private var observedJitterBufferMaxMs: Double? = null
    private var lastAudioBytesSent = 0L
    private var lastAudioBytesReceived = 0L
    private var lastAudioJitterBufferDelaySeconds = 0.0
    private var lastAudioJitterBufferTargetDelaySeconds = 0.0
    private var lastAudioJitterBufferMinimumDelaySeconds = 0.0
    private var lastAudioJitterBufferEmittedCount = 0L
    private var captureWindowStartMs = 0L
    private var captureWindowFrames = 0
    private var gameAudioSendConfirmed = false
    private var gameAudioReceiveConfirmed = false
    private var stagnantDecodeIntervals = 0
    private var axisSendLogCounter = 0
    private var axisReceiveLogCounter = 0
    @Volatile private var controlPacketsSent = 0L
    @Volatile private var controlPacketsReceived = 0L
    @Volatile private var lastControlSentMs = 0L
    @Volatile private var lastControlReceivedMs = 0L
    private var droppedAnalogPackets = 0L
    @Volatile private var controlBufferedBytes = 0L
    @Volatile private var digitalQueueDepth = 0
    @Volatile private var analogQueueDepth = 0
    private var lastBufferedAmountLogMs = 0L
    private var pendingLatestAnalogMessage: String? = null
    @Volatile private var diagnostics = BetaDiagnostics()
    private var remoteDescriptionSet = false
    private val pendingCandidates = mutableListOf<IceCandidate>()
    @Volatile private var closed = false
    @Volatile private var iceRestartInProgress = false
    private var relayCandidatesGathered = 0
    // Identifies the newest connection attempt. TURN lookups can outlive close()+initialize()
    // by up to a minute, and `closed` alone cannot tell an old lookup from the current one.
    private val attempts = AttemptGate()

    fun initialize() {
        synchronized(lock) {
            if (factory != null) return
            closed = false
            val initializationOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setFieldTrials(StreamingLatencyPolicy.RECEIVE_FIELD_TRIALS)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initializationOptions)
            Log.d(TAG, "VIDEO_RECEIVE_LOW_LATENCY_CONFIG: minPlayoutMs=0 maxPlayoutMs=${StreamingLatencyPolicy.RECEIVE_PLAYOUT_MAX_MS} minDecodePacingMs=${StreamingLatencyPolicy.RECEIVE_MIN_DECODE_PACING_MS} decodeCatchupThresholdFrames=${StreamingLatencyPolicy.RECEIVE_MAX_DECODE_QUEUE_FRAMES} hardQueueCap=false jitterBuffer=enabled")
            logH264CodecCapabilities()
            Log.d(TAG, "GAMING_PLAYOUT_MODE: avSync=false videoStream=$VIDEO_STREAM_ID audioStream=$AUDIO_STREAM_ID reason=prevent_audio_playout_buffer_from_raising_video_minimum")
            audioStreaming.onStatus = { status ->
                Log.d(TAG, status)
                onAudioStatus?.invoke(status)
            }
            audioDeviceModule = audioStreaming.createAudioDeviceModule()
            factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                .createPeerConnectionFactory()
            ownsFactory = true
        }
        Log.d(TAG, "WebRTC factory initialized")
    }

    fun initialize(sharedResources: SharedWebRtcResources) {
        synchronized(lock) {
            if (factory != null) return
            closed = false
            factory = sharedResources.factory
            ownsFactory = false
        }
        Log.d(TAG, "WebRTC manager initialized with shared host factory")
    }

    fun eglContext(): EglBase.Context = eglBase.eglBaseContext

    fun sharedWebRtcResources(): SharedWebRtcResources? = factory?.let(::SharedWebRtcResources)

    fun sharedHostMedia(): SharedHostMedia? {
        val video = screenTrack ?: return null
        return SharedHostMedia(video, localAudioTrack, adaptiveProfile, baseCaptureFps)
    }

    fun createPeerConnection(createControlChannel: Boolean, onSuccess: () -> Unit, onError: (String) -> Unit) {
        ownsControllerChannels = createControlChannel
        val currentFactory = synchronized(lock) {
            if (peer != null) { Log.w(TAG, "PeerConnection creation skipped: already created"); onSuccess(); return }
            factory
        }
        if (currentFactory == null) { onError("WebRTC factory has not been initialized"); return }
        val attempt = attempts.begin()
        Log.d(TAG, "TURN request started")
        TurnServerManager.fetchIceServers { result ->
            if (closed || !attempts.isCurrent(attempt)) {
                Log.w(TAG, "STALE_TURN_RESULT_IGNORED: attempt=$attempt closed=$closed")
                return@fetchIceServers
            }
            val servers = result.getOrElse { error ->
                Log.e(TAG, "TURN request failure; using STUN fallback", error)
                listOf(
                    PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
                    PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                    PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
                )
            }
            if (result.isSuccess) Log.d(TAG, "TURN request success")
            Log.d(TAG, "ICE servers loaded: ${servers.size}")
            val config = PeerConnection.RTCConfiguration(servers).apply {
                iceTransportsType = PeerConnection.IceTransportsType.ALL
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
                enableDscp = true
                enableCpuOveruseDetection = true
                suspendBelowMinBitrate = false
                screencastMinBitrate = 100_000
                audioJitterBufferFastAccelerate = true
            }
            val created = currentFactory.createPeerConnection(config, observer())
            if (created == null) { onError("WebRTC failed to create PeerConnection"); return@fetchIceServers }
            // The session may have been closed or restarted while the native peer was built.
            // Never replace a live peer: its stats collector and channels would be orphaned.
            val accepted = synchronized(lock) {
                (!closed && peer == null && attempts.isCurrent(attempt)).also { if (it) peer = created }
            }
            if (!accepted) {
                Log.w(TAG, "DUPLICATE_PEER_DISCARDED: attempt=$attempt")
                try { created.dispose() } catch (_: Exception) {}
                return@fetchIceServers
            }
            Log.d(TAG, "PeerConnection created")
            if (createControlChannel) {
                registerDataChannel(created.createDataChannel(CONTROL_CHANNEL, DataChannel.Init().apply { ordered = true }), "local")
                registerDataChannel(created.createDataChannel(AXIS_CHANNEL, DataChannel.Init().apply { ordered = false; maxRetransmits = 0 }), "local")
            }
            startStatsCollector()
            onSuccess()
        }
    }

    fun attachSharedHostMedia(media: SharedHostMedia) {
        val currentPeer = peer ?: error("PeerConnection has not been created")
        val sender = currentPeer.addTrack(media.videoTrack, listOf(VIDEO_STREAM_ID))
        check(sender != null) { "Failed to attach shared host video track" }
        videoSender = sender
        adaptiveProfile = media.profile
        baseCaptureFps = media.fps
        adaptationLevel = 0
        resetVideoAdaptationEvidence()
        configureVideoSender(sender, media.profile, media.fps)
        preferH264WithFallback()
        media.audioTrack?.let { audio ->
            val audioSender = currentPeer.addTrack(audio, listOf(AUDIO_STREAM_ID))
            check(audioSender != null) { "Failed to attach shared host audio track" }
            currentPeer.setAudioRecording(true)
            Log.d(TAG, "Shared host audio track attached: trackId=${audio.id()} sender=${audioSender.id()}")
        }
        Log.d(TAG, "Shared host media attached: videoTrack=${media.videoTrack.id()} audioTrack=${media.audioTrack?.id() ?: "none"}")
        logVideoTransceivers("shared host tracks attached before offer")
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate?) {
            candidate ?: return
            val type = candidateType(candidate.sdp)
            if (type == "relay") relayCandidatesGathered++
            updateDiagnostics { copy(relayCandidatesGathered = relayCandidatesGathered) }
            Log.d(TAG, "ICE candidate generated: mid=${candidate.sdpMid} mLine=${candidate.sdpMLineIndex} type=$type relayCount=$relayCandidatesGathered")
            onIceCandidateReady?.invoke(candidate)
        }
        override fun onIceCandidateError(event: IceCandidateErrorEvent?) {
            event ?: return
            val serverType = if (event.url.startsWith("turn", ignoreCase = true)) "relay" else "stun"
            Log.e(TAG, "ICE_CANDIDATE_ERROR: serverType=$serverType code=${event.errorCode}")
        }
        override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) {
            event ?: return
            Log.d(TAG, "ICE CANDIDATE PAIR CHANGED: reason=${event.reason} localType=${candidateType(event.local.sdp)} remoteType=${candidateType(event.remote.sdp)} estimatedDisconnectedMs=${event.estimatedDisconnectedTimeMs}")
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {
            Log.d(TAG, "PeerConnection state: $state")
            state?.let { updateDiagnostics { copy(connectionState = it.name, connectionStateChangedAtMs = android.os.SystemClock.elapsedRealtime()) }; onConnectionStateChanged?.invoke(it) }
        }
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            Log.d(TAG, "ICE connection state: $state")
            state?.let { updateDiagnostics { copy(iceState = it.name) } }
        }
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
            Log.d(TAG, "ICE gathering state: $state relayCandidates=$relayCandidatesGathered")
            state?.let { onIceGatheringStateChanged?.invoke(it) }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState?) { Log.d(TAG, "Signaling state: $state") }
        override fun onDataChannel(channel: DataChannel?) { registerDataChannel(channel, "remote") }
        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
            handleRemoteVideoTrack(receiver?.track(), "onAddTrack")
        }
        override fun onTrack(transceiver: RtpTransceiver?) {
            if (transceiver == null) return
            Log.d(TAG, "Remote transceiver: mid=${transceiver.mid} direction=${transceiver.direction} currentDirection=${transceiver.currentDirection} stopped=${transceiver.isStopped}")
            handleRemoteVideoTrack(transceiver.receiver.track(), "onTrack")
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onRenegotiationNeeded() { Log.d(TAG, "Renegotiation needed") }
    }

    private fun handleRemoteVideoTrack(mediaTrack: MediaStreamTrack?, callback: String) {
        if (mediaTrack is AudioTrack) {
            mediaTrack.setEnabled(true)
            remoteGameAudioTrack = mediaTrack
            if (gameAudioVolume != 1f) mediaTrack.setVolume(gameAudioVolume.toDouble()) // kept after a reconnect
            attachGameLevelSink()
            peer?.setAudioPlayout(true)
            Log.d(TAG, "GAME_AUDIO_REMOTE_TRACK_RECEIVED: callback=$callback id=${mediaTrack.id()}")
            Log.d(TAG, "GAME_AUDIO_PLAYOUT_ACTIVE: enabled=${mediaTrack.enabled()}")
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val routes = audioManager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).joinToString { "${it.productName}/${it.type}" }
            Log.d(TAG, "GAME_AUDIO_ROUTE: usage=GAME content=MUSIC availableOutputs=$routes mediaVolume=${audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)}/${audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)} muted=${audioManager.isStreamMute(android.media.AudioManager.STREAM_MUSIC)}")
            onAudioStatus?.invoke("GAME_AUDIO_REMOTE_TRACK_RECEIVED")
            return
        }
        val track = mediaTrack as? VideoTrack ?: return
        if (remoteVideoTrack === track) {
            Log.d(TAG, "Duplicate remote video callback ignored: callback=$callback id=${track.id()}")
            return
        }
        remoteVideoTrack = track
        track.setEnabled(true)
        track.setShouldReceive(true)
        Log.d(TAG, "REMOTE VIDEO TRACK RECEIVED: callback=$callback id=${track.id()} kind=${track.kind()} state=${track.state()}")
        Log.d(TAG, "REMOTE VIDEO TRACK ENABLED: enabled=${track.enabled()} shouldReceive=${track.shouldReceive()}")
        // Keep decoded frames on the direct VideoTrack -> SurfaceViewRenderer path. Runtime
        // decode FPS/resolution/drop metrics come from RTCStats instead of a second per-frame sink.
        onRemoteVideoTrack?.invoke(track)
    }

    private fun registerDataChannel(channel: DataChannel?, origin: String) {
        channel ?: return
        if (channel.label() == VOICE_CHANNEL) return registerVoiceChannel(channel)
        val isAxis = channel.label() == AXIS_CHANNEL
        val previous = if (isAxis) axisDataChannel else dataChannel
        previous?.takeIf { it !== channel }?.let { try { it.unregisterObserver(); it.close(); it.dispose() } catch (_: Exception) {} }
        if (isAxis) axisDataChannel = channel else dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onStateChange() {
                val state = channel.state()
                Log.d(TAG, "DataChannel state ($origin/${channel.label()}): $state")
                onDataChannelStateChanged?.invoke(channel.label(), state)
                if (state == DataChannel.State.CLOSING || state == DataChannel.State.CLOSED) {
                    val isCurrent = if (isAxis) axisDataChannel === channel else dataChannel === channel
                    if (isCurrent) recoverControllerChannels("${channel.label()} $state")
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer?) {
                buffer ?: return
                val size = buffer.data.remaining()
                if (buffer.binary || !SessionSecurityPolicy.validControlPayloadSize(size)) {
                    Log.w(TAG, "CONTROL_PAYLOAD_REJECTED: binary=${buffer.binary} bytes=$size")
                    return
                }
                val bytes = ByteArray(size); buffer.data.get(bytes)
                String(bytes, Charsets.UTF_8).let {
                    controlPacketsReceived++
                    lastControlReceivedMs = android.os.SystemClock.elapsedRealtime()
                    if (++axisReceiveLogCounter % 120 == 1) Log.d(TAG, "CONTROL_RECEIVE_SUMMARY: packets=$axisReceiveLogCounter channel=${channel.label()} type=${it.substringBefore('|')}")
                    try {
                        onControlMessageReceived?.invoke(it)
                    } catch (error: Exception) {
                        controlDispatchFailures++
                        Log.e(TAG, "CONTROL_DISPATCH_FAILED: failures=$controlDispatchFailures channel=${channel.label()} type=${it.substringBefore('|')}", error)
                    }
                }
            }
            override fun onBufferedAmountChange(previousAmount: Long) {
                val currentAmount = channel.bufferedAmount()
                controlBufferedBytes = currentAmount
                if (isAxis) analogQueueDepth = if (currentAmount == 0L) 0 else 1
                else digitalQueueDepth = if (currentAmount == 0L) 0 else 1
                val now = android.os.SystemClock.elapsedRealtime()
                if (currentAmount >= ControllerTransportPolicy.MAX_ANALOG_BUFFERED_BYTES || now - lastBufferedAmountLogMs >= 1_000L) {
                    lastBufferedAmountLogMs = now
                    Log.d(TAG, "CONTROL_BUFFERED_AMOUNT: channel=${channel.label()} previous=$previousAmount current=$currentAmount")
                }
                if (isAxis && currentAmount < ControllerTransportPolicy.MAX_ANALOG_BUFFERED_BYTES) {
                    val latest = synchronized(lock) { pendingLatestAnalogMessage.also { pendingLatestAnalogMessage = null } }
                    if (latest != null) {
                        Log.d(TAG, "CONTROL_ANALOG_QUEUE_DEPTH: 1 action=FLUSH_LATEST")
                        sendControlMessage(latest, realtimeAnalog = true)
                    }
                }
            }
        })
        Log.d(TAG, "DataChannel received/created ($origin): label=${channel.label()} state=${channel.state()}")
        // A local or fast peer can open the channel before the observer was attached; report it so state is not missed.
        if (channel.state() == DataChannel.State.OPEN) onDataChannelStateChanged?.invoke(channel.label(), DataChannel.State.OPEN)
    }

    /** Host only, and only after the joiner said it knows voice chat: 4.1 would mistake this channel for its controls. */
    fun openVoiceChannel() {
        val current = peer ?: return
        if (closed || voiceChannel != null) return
        registerVoiceChannel(current.createDataChannel(VOICE_CHANNEL, DataChannel.Init().apply { ordered = true }) ?: return)
    }

    private fun registerVoiceChannel(channel: DataChannel) {
        dropVoiceChannel()
        voiceChannel = channel
        var announced = false
        fun state() {
            if (voiceChannel !== channel) return
            val open = channel.state() == DataChannel.State.OPEN
            Log.d(TAG, "VOICE_CHANNEL: ${channel.state()}")
            if (channel.state() == DataChannel.State.CLOSED) voiceChannel = null // a new one may be opened
            if (open != announced) { announced = open; onVoiceChannel?.invoke(open) }
        }
        channel.registerObserver(object : DataChannel.Observer {
            override fun onStateChange() = state()
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onMessage(buffer: DataChannel.Buffer?) {
                buffer ?: return
                val size = buffer.data.remaining()
                if (buffer.binary || size !in 1..VoicePolicy.MAX_SIGNAL_BYTES || voiceChannel !== channel) return
                val bytes = ByteArray(size); buffer.data.get(bytes)
                onVoiceSignal?.invoke(String(bytes, Charsets.UTF_8))
            }
        })
        if (channel.state() == DataChannel.State.OPEN) state()
    }

    fun sendVoiceSignal(text: String): Boolean {
        val channel = voiceChannel ?: return false
        // Leaving a session closes the channel on another thread. Never let it disappear in the middle of a send.
        if (!voiceUse.tryLock(100, java.util.concurrent.TimeUnit.MILLISECONDS)) return false
        return try {
            voiceChannel === channel && channel.state() == DataChannel.State.OPEN &&
                channel.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8)), false))
        } catch (error: IllegalStateException) { false } finally { voiceUse.unlock() }
    }

    private fun dropVoiceChannel() {
        val old = voiceChannel ?: return
        voiceChannel = null
        val held = voiceUse.tryLock(100, java.util.concurrent.TimeUnit.MILLISECONDS)
        try { old.unregisterObserver(); old.close(); old.dispose() } catch (_: Exception) {} finally { if (held) voiceUse.unlock() }
    }

    /** Reports how loud the game is on this device. Voice chat uses it to tell game sound from the player. */
    fun setGameLevelListener(listener: ((Float) -> Unit)?) {
        gameLevelListener = listener
        audioStreaming.levelListener = listener
        if (listener == null) detachGameLevelSink() else attachGameLevelSink()
    }

    private fun attachGameLevelSink() = synchronized(lock) {
        val track = remoteGameAudioTrack ?: return@synchronized
        if (gameLevelListener == null || gameLevelSink != null) return@synchronized
        val sink = object : AudioTrackSink {
            override fun onData(audio: ByteBuffer, bits: Int, rate: Int, channels: Int, frames: Int, time: Long) {
                if (bits == 16) gameLevelListener?.invoke(VoiceDsp.level16(audio, frames * channels))
            }
        }
        try { track.addSink(sink); gameLevelSink = sink } catch (error: Exception) { Log.w(TAG, "GAME_LEVEL_UNAVAILABLE", error) }
    }

    private fun detachGameLevelSink() = synchronized(lock) {
        gameLevelSink?.let { sink -> try { remoteGameAudioTrack?.removeSink(sink) } catch (_: Exception) {} }
        gameLevelSink = null
    }

    private fun startStatsCollector() {
        if (statsThread != null) return
        statsThread = HandlerThread("DroidLinkStats").also { it.start() }
        val handler = Handler(statsThread!!.looper)
        statsHandler = handler
        // Only one tracked stats request at a time. A missing callback or a malformed
        // report must never permanently disable measurement or queue more work.
        val current = peer ?: return
        var sequence = 0L
        fun collect() {
            if (statsHandler !== handler || peer !== current || closed) return
            val request = ++sequence
            val started = android.os.SystemClock.elapsedRealtime()
            val timeout = Runnable {
                if (sequence == request && statsHandler === handler) {
                    sequence++
                    Log.w(TAG, "WEBRTC_STATS_TIMEOUT: retrying")
                    handler.postDelayed({ collect() }, 1_000L)
                }
            }
            handler.postDelayed(timeout, 4_000L)
            try {
                current.getStats { report ->
                    handler.post {
                        if (statsHandler !== handler || peer !== current || closed || sequence != request) return@post
                        handler.removeCallbacks(timeout)
                        sequence++
                        try {
                            logStats(report)
                        } catch (error: Exception) {
                            Log.w(TAG, "WEBRTC_STATS_FAILED: retrying without interrupting media", error)
                        }
                        handler.postDelayed({ collect() }, (5_000L -
                            (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1_000L))
                    }
                }
            } catch (error: Exception) {
                handler.removeCallbacks(timeout)
                sequence++
                Log.w(TAG, "WEBRTC_GET_STATS_FAILED: retrying", error)
                handler.postDelayed({ collect() }, 2_000L)
            }
        }
        handler.postDelayed({ collect() }, 1_000L)
        startLinkGuard(handler, current)
    }

    /** Host side only: watches for a growing queue twice a second, far sooner than the five-second report. */
    private fun startLinkGuard(handler: Handler, current: PeerConnection) {
        linkGuard.reset(); linkBytes = 0L; linkBytesAtMs = 0L
        fun live() = statsHandler === handler && peer === current && !closed
        fun next() { if (live()) handler.postDelayed({ checkLink(handler, current, ::live, ::next) }, HostLinkGuard.SAMPLE_MS) }
        next()
    }

    private fun checkLink(handler: Handler, current: PeerConnection, live: () -> Boolean, next: () -> Unit) {
        if (!live()) return
        if (videoSender == null || current.connectionState() != PeerConnection.PeerConnectionState.CONNECTED) return next()
        var answered = false
        // A report that never arrives must not end the watch.
        val timeout = Runnable { if (!answered) { answered = true; next() } }
        handler.postDelayed(timeout, 3_000L)
        try {
            current.getStats { report -> handler.post {
                if (answered || !live()) return@post
                answered = true
                handler.removeCallbacks(timeout)
                try {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val sample = HostLinkSample.from(report)
                    val sent = if (linkBytesAtMs == 0L) null else VideoStatsPolicy.bitrateBps(sample.bytesSent, linkBytes, now - linkBytesAtMs)
                    linkBytes = sample.bytesSent; linkBytesAtMs = now
                    if (linkGuard.observe(now, sample.rttMs, sent, configuredVideoMaxBitrateBps)) applyLinkCeiling(sample.rttMs, sent)
                } catch (error: Exception) { Log.w(TAG, "HOST_LINK_GUARD_FAILED", error) }
                next()
            } }
        } catch (error: Exception) {
            Log.w(TAG, "HOST_LINK_GUARD_STATS_FAILED", error)
            handler.removeCallbacks(timeout)
            if (!answered) { answered = true; next() }
        }
    }

    private fun linkCeiling(bps: Int) = minOf(bps, linkGuard.capBps ?: bps)

    private fun applyLinkCeiling(rttMs: Double?, sentBps: Long?) {
        val sender = videoSender ?: return
        val parameters = sender.parameters
        val ceiling = linkCeiling(configuredVideoMaxBitrateBps)
        parameters.encodings.forEach { it.maxBitrateBps = ceiling }
        val applied = sender.setParameters(parameters)
        if (applied) {
            videoAdaptationReason = if (linkGuard.capBps == null) "Host connection recovered" else "Host connection is congested"
            updateDiagnostics { copy(targetVideoBitrateBps = ceiling.toLong(), videoAdaptationReason = this@WebRtcManager.videoAdaptationReason) }
        }
        Log.w(TAG, "HOST_LINK_GUARD: ceiling=$ceiling applied=$applied queueMs=${format(linkGuard.queueMs)} rttMs=${format(rttMs)} sentBps=$sentBps level=$adaptationLevel")
    }

    private fun logStats(report: RTCStatsReport) {
        var bytesSent = 0L; var bytesReceived = 0L
        var framesEncoded = 0L; var framesDecoded = 0L; var framesDropped = 0L; var framesDroppedByEncoder = 0L
        var framesCaptured = 0L; var framesReceived = 0L; var framesRendered = 0L; var packetsReceived = 0L; var packetsSent = 0L
        var packetsLost = 0L; var rttMs: Double? = null; var jitterMs: Double? = null; var availableSendBps: Double? = null
        var totalEncodeTimeSeconds = 0.0; var totalDecodeTimeSeconds = 0.0; var totalCaptureDelaySeconds = 0.0
        var jitterBufferDelaySeconds = 0.0; var jitterBufferTargetDelaySeconds = 0.0; var jitterBufferMinimumDelaySeconds = 0.0; var jitterBufferEmittedCount = 0L
        var audioBytesSent = 0L; var audioPacketsSent = 0L; var audioBytesReceived = 0L; var audioPacketsReceived = 0L
        var audioJitterBufferDelaySeconds = 0.0; var audioJitterBufferTargetDelaySeconds = 0.0; var audioJitterBufferMinimumDelaySeconds = 0.0; var audioJitterBufferEmittedCount = 0L
        var audioConcealedSamples = 0L; var audioConcealmentEvents = 0L
        var codecId: String? = null; var encoderImplementation: String? = null; var decoderImplementation: String? = null
        var encodedWidth: Int? = null; var encodedHeight: Int? = null; var decodedWidth: Int? = null; var decodedHeight: Int? = null
        var qualityLimitationReason: String? = null; var reportedTargetBitrateBps: Long? = null
        var keyFramesEncoded = 0L; var keyFramesDecoded = 0L; var nackCount = 0L; var pliCount = 0L; var firCount = 0L
        var hasOutboundVideo = false; var hasInboundVideo = false; var hasFramesRenderedStat = false; var hasDecodedFrameCounter = false
        var inboundPacketsLost = 0L; var remoteInboundPacketsLost = 0L
        var inboundJitterMs: Double? = null; var remoteInboundJitterMs: Double? = null
        var selectedPair: RTCStats? = null
        val selectedPairId = report.statsMap.values.firstNotNullOfOrNull { if (it.type == "transport") it.members["selectedCandidatePairId"]?.toString() else null }
        report.statsMap.values.forEach { stat ->
            val m = stat.members
            val kind = (m["kind"] ?: m["mediaType"])?.toString()
            when (stat.type) {
                "outbound-rtp" -> if (kind == "video") {
                    hasOutboundVideo = true
                    bytesSent += number(m["bytesSent"])
                    packetsSent += number(m["packetsSent"])
                    framesEncoded += number(m["framesEncoded"])
                    framesDroppedByEncoder += number(m["framesDroppedByEncoder"])
                    encodedWidth = (m["frameWidth"] as? Number)?.toInt() ?: encodedWidth
                    encodedHeight = (m["frameHeight"] as? Number)?.toInt() ?: encodedHeight
                    totalEncodeTimeSeconds += (m["totalEncodeTime"] as? Number)?.toDouble() ?: 0.0
                    codecId = m["codecId"]?.toString() ?: codecId
                    encoderImplementation = m["encoderImplementation"]?.toString() ?: encoderImplementation
                    qualityLimitationReason = m["qualityLimitationReason"]?.toString() ?: qualityLimitationReason
                    reportedTargetBitrateBps = (m["targetBitrate"] as? Number)?.toLong() ?: reportedTargetBitrateBps
                    keyFramesEncoded += number(m["keyFramesEncoded"])
                    nackCount += number(m["nackCount"]); pliCount += number(m["pliCount"]); firCount += number(m["firCount"])
                } else if (kind == "audio") { audioBytesSent += number(m["bytesSent"]); audioPacketsSent += number(m["packetsSent"]) }
                "inbound-rtp" -> if (kind == "video") {
                    hasInboundVideo = true
                    bytesReceived += number(m["bytesReceived"])
                    packetsReceived += number(m["packetsReceived"])
                    framesReceived += number(m["framesReceived"])
                    hasDecodedFrameCounter = hasDecodedFrameCounter || m["framesDecoded"] is Number
                    framesDecoded += number(m["framesDecoded"])
                    if (m["framesRendered"] is Number) { hasFramesRenderedStat = true; framesRendered += number(m["framesRendered"]) }
                    framesDropped += number(m["framesDropped"])
                    inboundPacketsLost += number(m["packetsLost"])
                    inboundJitterMs = (m["jitter"] as? Number)?.toDouble()?.times(1_000.0)
                    decodedWidth = (m["frameWidth"] as? Number)?.toInt() ?: decodedWidth
                    decodedHeight = (m["frameHeight"] as? Number)?.toInt() ?: decodedHeight
                    codecId = m["codecId"]?.toString() ?: codecId
                    decoderImplementation = m["decoderImplementation"]?.toString() ?: decoderImplementation
                    keyFramesDecoded += number(m["keyFramesDecoded"])
                    nackCount += number(m["nackCount"]); pliCount += number(m["pliCount"]); firCount += number(m["firCount"])
                    totalDecodeTimeSeconds += (m["totalDecodeTime"] as? Number)?.toDouble() ?: 0.0
                    jitterBufferDelaySeconds += (m["jitterBufferDelay"] as? Number)?.toDouble() ?: 0.0
                    jitterBufferTargetDelaySeconds += (m["jitterBufferTargetDelay"] as? Number)?.toDouble() ?: 0.0
                    jitterBufferMinimumDelaySeconds += (m["jitterBufferMinimumDelay"] as? Number)?.toDouble() ?: 0.0
                    jitterBufferEmittedCount += number(m["jitterBufferEmittedCount"])
                } else if (kind == "audio") {
                    audioBytesReceived += number(m["bytesReceived"]); audioPacketsReceived += number(m["packetsReceived"])
                    audioJitterBufferDelaySeconds += (m["jitterBufferDelay"] as? Number)?.toDouble() ?: 0.0
                    audioJitterBufferTargetDelaySeconds += (m["jitterBufferTargetDelay"] as? Number)?.toDouble() ?: 0.0
                    audioJitterBufferMinimumDelaySeconds += (m["jitterBufferMinimumDelay"] as? Number)?.toDouble() ?: 0.0
                    audioJitterBufferEmittedCount += number(m["jitterBufferEmittedCount"])
                    audioConcealedSamples += number(m["concealedSamples"])
                    audioConcealmentEvents += number(m["concealmentEvents"])
                }
                "media-source" -> if (kind == "video") {
                    framesCaptured += number(m["frames"] ?: m["framesCaptured"])
                    totalCaptureDelaySeconds += (m["totalCaptureDelay"] as? Number)?.toDouble() ?: 0.0
                }
                "remote-inbound-rtp" -> if (kind == "video") {
                    remoteInboundPacketsLost += number(m["packetsLost"])
                    rttMs = (m["roundTripTime"] as? Number)?.toDouble()?.times(1_000.0)
                    remoteInboundJitterMs = (m["jitter"] as? Number)?.toDouble()?.times(1_000.0)
                }
                "candidate-pair" -> if (m["state"] == "succeeded" && m["nominated"] == true) {
                    if (selectedPairId == null || stat.id == selectedPairId) selectedPair = stat
                }
            }
        }
        packetsLost = if (hasInboundVideo) inboundPacketsLost else remoteInboundPacketsLost
        jitterMs = if (hasInboundVideo) inboundJitterMs else remoteInboundJitterMs
        (selectedPair ?: selectedPairId?.let(report.statsMap::get))?.members?.let { selectedMembers ->
            availableSendBps = (selectedMembers["availableOutgoingBitrate"] as? Number)?.toDouble()
            rttMs = rttMs ?: (selectedMembers["currentRoundTripTime"] as? Number)?.toDouble()?.times(1_000.0)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val elapsed = (now - lastStatsTimestampMs).coerceAtLeast(1L)
        val sendBitrate = if (lastStatsTimestampMs == 0L) null else VideoStatsPolicy.bitrateBps(bytesSent, lastBytesSent, elapsed)
        val receiveBitrate = if (lastStatsTimestampMs == 0L) null else VideoStatsPolicy.bitrateBps(bytesReceived, lastBytesReceived, elapsed)
        val encodedFps = if (lastStatsTimestampMs == 0L || !hasOutboundVideo) null else VideoStatsPolicy.ratePerSecond(framesEncoded, lastFramesEncoded, elapsed)
        val receivedFps = if (lastStatsTimestampMs == 0L || !hasInboundVideo) null else VideoStatsPolicy.ratePerSecond(framesReceived, lastFramesReceived, elapsed)
        val decodedFps = if (lastStatsTimestampMs == 0L || !hasInboundVideo) null else VideoStatsPolicy.ratePerSecond(framesDecoded, lastFramesDecoded, elapsed)
        val renderedFps = if (lastStatsTimestampMs == 0L || !hasFramesRenderedStat) null else VideoStatsPolicy.ratePerSecond(framesRendered, lastFramesRendered, elapsed)
        val captureDelta = (framesCaptured - lastFramesCaptured).coerceAtLeast(0L)
        val encodeDelta = (framesEncoded - lastFramesEncoded).coerceAtLeast(0L)
        val decodeDelta = (framesDecoded - lastFramesDecoded).coerceAtLeast(0L)
        val droppedFramesDelta = (framesDropped - lastFramesDropped).coerceAtLeast(0L)
        val encoderPressure = (captureDelta - encodeDelta).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        // RTCStats exposes cumulative frame counters but no instantaneous queue depths in this
        // SDK. Differences between those cumulative counters include drops and are not queues.
        val encoderQueueDepth: Int? = null
        val decoderQueueDepth: Int? = null
        val renderQueueDepth: Int? = null
        val captureLatencyMs = if (captureDelta > 0L) (totalCaptureDelaySeconds - lastTotalCaptureDelaySeconds).coerceAtLeast(0.0) * 1_000.0 / captureDelta else null
        val encodeTimeMs = if (encodeDelta > 0L) (totalEncodeTimeSeconds - lastTotalEncodeTimeSeconds).coerceAtLeast(0.0) * 1_000.0 / encodeDelta else null
        val decodeTimeMs = if (decodeDelta > 0L) (totalDecodeTimeSeconds - lastTotalDecodeTimeSeconds).coerceAtLeast(0.0) * 1_000.0 / decodeDelta else null
        val processingLatencyMs = decodeTimeMs
        val jitterBufferMs = VideoStatsPolicy.intervalAverageMs(jitterBufferDelaySeconds, lastJitterBufferDelaySeconds, jitterBufferEmittedCount, lastJitterBufferEmittedCount)
        val jitterBufferTargetMs = VideoStatsPolicy.intervalAverageMs(jitterBufferTargetDelaySeconds, lastJitterBufferTargetDelaySeconds, jitterBufferEmittedCount, lastJitterBufferEmittedCount)
        val jitterBufferMinimumMs = VideoStatsPolicy.intervalAverageMs(jitterBufferMinimumDelaySeconds, lastJitterBufferMinimumDelaySeconds, jitterBufferEmittedCount, lastJitterBufferEmittedCount)
        val jitterBufferTrend = VideoStatsPolicy.trend(jitterBufferMs, lastJitterBufferIntervalMs)
        val audioJitterBufferMs = VideoStatsPolicy.intervalAverageMs(audioJitterBufferDelaySeconds, lastAudioJitterBufferDelaySeconds, audioJitterBufferEmittedCount, lastAudioJitterBufferEmittedCount)
        val audioJitterBufferTargetMs = VideoStatsPolicy.intervalAverageMs(audioJitterBufferTargetDelaySeconds, lastAudioJitterBufferTargetDelaySeconds, audioJitterBufferEmittedCount, lastAudioJitterBufferEmittedCount)
        val audioJitterBufferMinimumMs = VideoStatsPolicy.intervalAverageMs(audioJitterBufferMinimumDelaySeconds, lastAudioJitterBufferMinimumDelaySeconds, audioJitterBufferEmittedCount, lastAudioJitterBufferEmittedCount)
        jitterBufferMs?.let {
            observedJitterBufferMinMs = minOf(observedJitterBufferMinMs ?: it, it)
            observedJitterBufferMaxMs = maxOf(observedJitterBufferMaxMs ?: it, it)
        }
        val currentVideoPackets = if (hasInboundVideo) packetsReceived else packetsSent
        val recentPacketLossPercent = if (lastStatsTimestampMs == 0L) null else VideoStatsPolicy.intervalPacketLossPercent(
            packetsLost,
            lastPacketsLost,
            currentVideoPackets,
            lastVideoPackets,
            packetCountIncludesLost = !hasInboundVideo
        )
        lastStatsTimestampMs = now; lastBytesSent = bytesSent; lastBytesReceived = bytesReceived
        if (framesDecoded > 0L && framesDecoded == lastFramesDecoded && diagnostics.connectionState == PeerConnection.PeerConnectionState.CONNECTED.name) {
            stagnantDecodeIntervals++
            if (stagnantDecodeIntervals >= 2) Log.e(TAG, "REMOTE VIDEO STALLED: framesDecoded has not advanced for ${stagnantDecodeIntervals * 5} seconds")
        } else {
            stagnantDecodeIntervals = 0
        }
        lastFramesDecoded = framesDecoded; lastFramesEncoded = framesEncoded; lastPacketsLost = packetsLost; lastVideoPackets = currentVideoPackets
        lastFramesCaptured = framesCaptured; lastFramesReceived = framesReceived; lastFramesRendered = framesRendered
        lastFramesDropped = framesDropped
        lastTotalCaptureDelaySeconds = totalCaptureDelaySeconds; lastTotalEncodeTimeSeconds = totalEncodeTimeSeconds
        lastTotalDecodeTimeSeconds = totalDecodeTimeSeconds
        lastJitterBufferDelaySeconds = jitterBufferDelaySeconds
        lastJitterBufferTargetDelaySeconds = jitterBufferTargetDelaySeconds
        lastJitterBufferMinimumDelaySeconds = jitterBufferMinimumDelaySeconds
        lastJitterBufferEmittedCount = jitterBufferEmittedCount
        lastJitterBufferIntervalMs = jitterBufferMs
        lastAudioJitterBufferDelaySeconds = audioJitterBufferDelaySeconds
        lastAudioJitterBufferTargetDelaySeconds = audioJitterBufferTargetDelaySeconds
        lastAudioJitterBufferMinimumDelaySeconds = audioJitterBufferMinimumDelaySeconds
        lastAudioJitterBufferEmittedCount = audioJitterBufferEmittedCount
        val pair = selectedPair ?: selectedPairId?.let(report.statsMap::get)
        val local = pair?.members?.get("localCandidateId")?.toString()?.let(report.statsMap::get)
        val remote = pair?.members?.get("remoteCandidateId")?.toString()?.let(report.statsMap::get)
        val localType = local?.members?.get("candidateType")?.toString() ?: "unknown"
        val remoteType = remote?.members?.get("candidateType")?.toString() ?: "unknown"
        val protocol = local?.members?.get("protocol")?.toString() ?: remote?.members?.get("protocol")?.toString() ?: "unknown"
        val route = if (localType == "relay" || remoteType == "relay") "TURN relay" else if (pair != null) "Direct P2P" else "Unknown"
        val pairText = "$localType ↔ $remoteType ($protocol)"
        val codec = codecId?.let(report.statsMap::get)?.members?.get("mimeType")?.toString() ?: "unknown"
        val renderLatencyMs = if (renderQueueDepth != null && renderQueueDepth > 0 && decodedFps != null && decodedFps > 0.0) renderQueueDepth * 1_000.0 / decodedFps else null
        // This is a component estimate, not cross-device motion-to-photon latency. It uses no
        // subtraction between device clocks. Each side only sees its own components; not shown in the UI.
        val estimatedPipelineDelayMs = listOfNotNull(captureLatencyMs, encodeTimeMs, rttMs?.div(2.0), jitterBufferMs, processingLatencyMs, renderLatencyMs).sum().takeIf { it > 0.0 }
        val decoderLimited = VideoStatsPolicy.decoderLimited(receivedFps, decodedFps, decodeTimeMs, droppedFramesDelta)
        val outboundTarget = when (adaptiveProfile) {
            "Sharper Video" -> VideoQualityPolicy.sharperTarget(baseCaptureFps, adaptationLevel)
            "Auto", "Balanced" -> VideoQualityPolicy.autoTarget(baseCaptureFps, adaptationLevel)
            "Low Latency" -> VideoQualityPolicy.lowLatencyTarget(baseCaptureFps, adaptationLevel)
            else -> VideoAdaptationTarget(configuredVideoMaxBitrateBps, baseCaptureFps, 1.0, 6_000_000.0)
        }
        val senderPressure = if (hasOutboundVideo) VideoQualityPolicy.senderPressure(
            target = outboundTarget,
            encodedFps = encodedFps,
            captureFps = diagnostics.captureFps,
            averageEncodeTimeMs = encodeTimeMs,
            qualityLimitationReason = qualityLimitationReason,
            rttMs = rttMs,
            jitterMs = jitterMs,
            recentLossPercent = recentPacketLossPercent,
            availableSendBps = availableSendBps
        ) else VideoPressure.UNKNOWN
        val bottleneck = when {
            jitterBufferTargetMs != null && jitterBufferTargetMs >= 120.0 -> "RECEIVE PLAYOUT LIMITED"
            jitterBufferMs != null && jitterBufferMs >= 120.0 -> "RECEIVE BUFFER LIMITED"
            diagnostics.captureFps != null && diagnostics.captureFps!! < 24.0 -> "HOST PERFORMANCE LIMITED"
            senderPressure == VideoPressure.ENCODER -> "ENCODER LIMITED"
            senderPressure == VideoPressure.BANDWIDTH || senderPressure == VideoPressure.SEVERE ||
                (hasInboundVideo && (recentPacketLossPercent ?: 0.0) >= 3.0) -> "BANDWIDTH LIMITED"
            decoderLimited -> "DECODER LIMITED"
            renderedFps != null && decodedFps != null && renderedFps < decodedFps * 0.72 -> "RENDER LIMITED"
            diagnostics.connectionState == PeerConnection.PeerConnectionState.CONNECTED.name &&
                ((hasInboundVideo && (decodedFps ?: 0.0) > 0.0) || (hasOutboundVideo && (encodedFps ?: 0.0) > 0.0)) -> "HEALTHY"
            else -> "UNKNOWN"
        }
        if (pair != null) Log.d(TAG, "SELECTED ICE CANDIDATE PAIR: route=$route pair=$pairText local=${candidateAddress(local)} remote=${candidateAddress(remote)}")
        if (codec != "unknown") Log.d(TAG, "SELECTED VIDEO CODEC: $codec encoder=${encoderImplementation ?: "unknown"} decoder=${decoderImplementation ?: "unknown"}")
        Log.d(TAG, "VIDEO_ENCODER_IMPLEMENTATION: ${encoderImplementation ?: "unknown"} type=${codecImplementationType(encoderImplementation)}")
        Log.d(TAG, "VIDEO_DECODER_IMPLEMENTATION: ${decoderImplementation ?: "unknown"} type=${codecImplementationType(decoderImplementation)}")
        if (hasOutboundVideo) runCatching { adaptVideoIfNeeded(now, encodedFps, encodeTimeMs, qualityLimitationReason, rttMs, jitterMs, recentLossPercent = recentPacketLossPercent, availableSendBps = availableSendBps) }.onFailure { Log.w(TAG, "VIDEO_ADAPTATION_FAILED", it) }
        val bitrate = if (hasInboundVideo) receiveBitrate else sendBitrate
        val encodedResolution = if (encodedWidth != null && encodedHeight != null) "${encodedWidth}×${encodedHeight}" else null
        val decodedResolution = if (decodedWidth != null && decodedHeight != null) "${decodedWidth}×${decodedHeight}" else null
        val displayedResolution = decodedResolution ?: encodedResolution
        val priorEncoder = diagnostics.encoderImplementation.takeUnless { it == "Unavailable" || it == "Unknown" }
        val priorDecoder = diagnostics.decoderImplementation.takeUnless { it == "Unavailable" || it == "Unknown" }
        updateDiagnostics {
            copy(
                route = route,
                statsUpdatedAtMs = now,
                candidatePair = pairText,
                rttMs = rttMs,
                resolution = displayedResolution ?: resolution,
                encodedResolution = encodedResolution ?: this.encodedResolution,
                decodedResolution = decodedResolution ?: this.decodedResolution,
                fps = decodedFps ?: encodedFps,
                videoBitrateBps = bitrate,
                targetVideoBitrateBps = reportedTargetBitrateBps ?: configuredVideoMaxBitrateBps.toLong().takeIf { it > 0L },
                recentPacketLossPercent = recentPacketLossPercent,
                packetLoss = packetsLost,
                jitterMs = jitterMs,
                framesEncoded = framesEncoded,
                framesReceived = framesReceived,
                framesDecoded = framesDecoded,
                hasDecodedFrameCounter = hasDecodedFrameCounter,
                framesRendered = framesRendered.takeIf { hasFramesRenderedStat },
                packetsReceived = packetsReceived,
                framesDropped = framesDropped,
                encodeFps = encodedFps,
                receiveFps = receivedFps,
                decodeFps = decodedFps,
                renderFps = renderedFps,
                availableOutgoingBitrateBps = availableSendBps?.toLong()?.takeIf { hasOutboundVideo },
                averageEncodeTimeMs = encodeTimeMs,
                averageDecodeTimeMs = decodeTimeMs,
                captureLatencyMs = captureLatencyMs,
                videoJitterBufferMs = jitterBufferMs,
                videoJitterBufferTargetMs = jitterBufferTargetMs,
                videoJitterBufferMinimumMs = jitterBufferMinimumMs,
                videoJitterBufferObservedMinMs = observedJitterBufferMinMs,
                videoJitterBufferObservedMaxMs = observedJitterBufferMaxMs,
                videoJitterBufferTrend = jitterBufferTrend,
                renderLatencyMs = renderLatencyMs,
                partialVideoPathEstimateMs = estimatedPipelineDelayMs,
                encoderQueueDepth = encoderQueueDepth,
                decoderQueueDepth = decoderQueueDepth,
                renderQueueDepth = renderQueueDepth,
                encoderImplementation = encoderImplementation ?: priorEncoder ?: "Unavailable",
                decoderImplementation = decoderImplementation ?: priorDecoder ?: "Unavailable",
                selectedVideoCodec = codec.takeUnless { it == "unknown" } ?: selectedVideoCodec,
                codecQualityLimitationReason = qualityLimitationReason ?: codecQualityLimitationReason,
                videoAdaptationReason = videoAdaptationReason,
                degradationPreference = degradationPreferenceName,
                videoBottleneck = bottleneck,
                gameAudioPacketsSent = audioPacketsSent,
                gameAudioBytesSent = audioBytesSent,
                gameAudioPacketsReceived = audioPacketsReceived,
                gameAudioBytesReceived = audioBytesReceived,
                audioJitterBufferMs = audioJitterBufferMs,
                audioJitterBufferTargetMs = audioJitterBufferTargetMs,
                audioJitterBufferMinimumMs = audioJitterBufferMinimumMs,
                audioConcealedSamples = audioConcealedSamples,
                audioConcealmentEvents = audioConcealmentEvents,
                audioPlayoutDelayMs = null,
                audioOutputRoute = "Android media/game route",
                audioTrackState = audioStreaming.outputState,
                audioUnderruns = null,
                avSyncMode = "Independent gaming playout",
                controlBufferedBytes = controlBufferedBytes,
                digitalQueueDepth = digitalQueueDepth,
                analogQueueDepth = analogQueueDepth,
                droppedStaleAnalogPackets = droppedAnalogPackets
            )
        }
        Log.d(TAG, "WEBRTC STATS: VIDEO BITRATE target=${reportedTargetBitrateBps ?: configuredVideoMaxBitrateBps} send=${sendBitrate ?: "unavailable"} receive=${receiveBitrate ?: "unavailable"} available=${if (hasOutboundVideo) format(availableSendBps) else "not-local-video"} PACKET LOSS total=$packetsLost recentPercent=${format(recentPacketLossPercent)} RTT_MS=${format(rttMs)} JITTER_MS=${format(jitterMs)}")
        Log.d(TAG, "VIDEO_RESOLUTION_PIPELINE: capture=${diagnostics.captureResolution} encoded=${encodedResolution ?: "unavailable"} decoded=${decodedResolution ?: "unavailable"} rendered=${diagnostics.renderedResolution}")
        Log.d(TAG, "VIDEO_FRAME_PIPELINE: captureFps=${format(diagnostics.captureFps)} encodedFps=${format(encodedFps)} receivedFps=${format(receivedFps)} decodedFps=${format(decodedFps)} renderedFps=${format(renderedFps)} framesCaptured=$framesCaptured encoded=$framesEncoded received=$framesReceived decoded=$framesDecoded rendered=${if (hasFramesRenderedStat) framesRendered else "unavailable"}")
        Log.d(TAG, "VIDEO_CODEC_DIAGNOSTICS: codec=$codec encoder=${encoderImplementation ?: "unknown"}/${codecImplementationType(encoderImplementation)} decoder=${decoderImplementation ?: "unknown"}/${codecImplementationType(decoderImplementation)} qualityLimitation=${qualityLimitationReason ?: "unavailable"}")
        Log.d(TAG, "VIDEO_RTCP_DIAGNOSTICS: keyFramesEncoded=$keyFramesEncoded keyFramesDecoded=$keyFramesDecoded nack=$nackCount pli=$pliCount fir=$firCount")
        Log.d(TAG, "VIDEO_ENCODE_FPS: ${format(encodedFps)}")
        Log.d(TAG, "VIDEO_ENCODE_TIME: intervalAvgMs=${format(encodeTimeMs)}")
        Log.d(TAG, "VIDEO_JITTER_BUFFER_INTERVAL: actualMs=${format(jitterBufferMs)} targetMs=${format(jitterBufferTargetMs)} minimumMs=${format(jitterBufferMinimumMs)} observedMinMs=${format(observedJitterBufferMinMs)} observedMaxMs=${format(observedJitterBufferMaxMs)} trend=$jitterBufferTrend emitted=$jitterBufferEmittedCount configuredMaxMs=${StreamingLatencyPolicy.RECEIVE_PLAYOUT_MAX_MS}")
        Log.d(TAG, "AUDIO_JITTER_BUFFER_INTERVAL: actualMs=${format(audioJitterBufferMs)} targetMs=${format(audioJitterBufferTargetMs)} minimumMs=${format(audioJitterBufferMinimumMs)} emitted=$audioJitterBufferEmittedCount concealedSamples=$audioConcealedSamples concealmentEvents=$audioConcealmentEvents playoutDelayMs=unavailable underruns=unavailable")
        Log.d(TAG, "VIDEO_PIPELINE_LATENCY: captureMs=${format(captureLatencyMs)} encodeMs=${format(encodeTimeMs)} jitterBufferIntervalAvgMs=${format(jitterBufferMs)} decodeMs=${format(processingLatencyMs)} renderQueueEstimateMs=${format(renderLatencyMs)}")
        Log.d(TAG, "VIDEO_QUEUE_DIAGNOSTICS: instantaneousDepths=unavailable encoderIntervalPressure=$encoderPressure droppedInboundDelta=$droppedFramesDelta droppedByEncoder=$framesDroppedByEncoder decodeCatchupThresholdFrames=${StreamingLatencyPolicy.RECEIVE_MAX_DECODE_QUEUE_FRAMES} hardQueueCap=false")
        Log.d(TAG, "VIDEO_QUALITY_STATE: bottleneck=$bottleneck adaptationLevel=$adaptationLevel reason=$videoAdaptationReason degradation=$degradationPreferenceName")
        Log.d(TAG, "VIDEO_PIPELINE_DELAY_ESTIMATE: estimatedMs=${format(estimatedPipelineDelayMs)} method=available-local-components+rtt/2+jitterBufferIntervalAvg+decode+renderQueueEstimate notCrossDeviceMotionToPhoton=true")
        Log.d(TAG, "VIDEO_DROPPED_FRAMES: $framesDropped")
        if (audioPacketsSent > 0L || audioBytesSent > lastAudioBytesSent) {
            Log.d(TAG, "GAME_AUDIO_RTP_PACKETS_SENT: $audioPacketsSent GAME_AUDIO_RTP_BYTES_SENT: $audioBytesSent")
            if (!gameAudioSendConfirmed) { gameAudioSendConfirmed = true; onAudioStatus?.invoke("GAME_AUDIO_SENDING_ACTIVE") }
        }
        if (audioPacketsReceived > 0L || audioBytesReceived > lastAudioBytesReceived) {
            Log.d(TAG, "GAME_AUDIO_RTP_PACKETS_RECEIVED: $audioPacketsReceived GAME_AUDIO_RTP_BYTES_RECEIVED: $audioBytesReceived")
            if (!gameAudioReceiveConfirmed) { gameAudioReceiveConfirmed = true; onAudioStatus?.invoke("GAME_AUDIO_PLAYOUT_ACTIVE") }
        }
        lastAudioBytesSent = audioBytesSent; lastAudioBytesReceived = audioBytesReceived
        Log.d(TAG, "CONTROL_DIGITAL_QUEUE_DEPTH: $digitalQueueDepth")
        Log.d(TAG, "CONTROL_ANALOG_QUEUE_DEPTH: $analogQueueDepth")
        Log.d(TAG, "CONTROL_BUFFERED_AMOUNT: aggregateBytes=$controlBufferedBytes")
    }

    private fun candidateAddress(stat: RTCStats?): String {
        val members = stat?.members ?: return "unknown"
        val address = members["address"] ?: members["ip"] ?: "unknown"
        return "$address:${members["port"] ?: "?"}"
    }

    private fun updateDiagnostics(block: BetaDiagnostics.() -> BetaDiagnostics) {
        val updated = synchronized(lock) { diagnostics.block().also { diagnostics = it } }
        onDiagnostics?.invoke(updated)
    }

    private fun number(value: Any?) = (value as? Number)?.toLong() ?: 0L
    private fun format(value: Double?) = value?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "n/a"
    private fun codecImplementationType(value: String?): String = when {
        value == null -> "unknown"
        value.contains("MediaCodec", true) || value.contains("OMX.", true) || value.contains("c2.", true) -> "hardware-or-platform"
        value.contains("libvpx", true) || value.contains("openh264", true) || value.contains("software", true) -> "software"
        else -> "unknown"
    }

    private fun logH264CodecCapabilities() {
        val codecs = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.toList() }.getOrElse {
            Log.w(TAG, "VIDEO_CODEC_CAPABILITY_SCAN_FAILED", it)
            return
        }
        codecs.filter { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals("video/avc", ignoreCase = true) }
        }.forEach { codec ->
            val capabilities = runCatching { codec.getCapabilitiesForType("video/avc") }.getOrNull()
            val lowLatency = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                capabilities?.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency) == true
            Log.d(TAG, "VIDEO_DECODER_CAPABILITY: name=${codec.name} hardware=${codec.isHardwareAccelerated} software=${codec.isSoftwareOnly} vendor=${codec.isVendor} h264=true androidLowLatencyFeature=$lowLatency")
        }
        Log.d(TAG, "VIDEO_DECODER_LOW_LATENCY_POLICY: nativeWebRtcDecoder=true zeroPlayoutDelay=true decodeCatchupThresholdFrames=${StreamingLatencyPolicy.RECEIVE_MAX_DECODE_QUEUE_FRAMES} hardQueueCap=false mediaFormatOverride=false reason=WebRTC decoder factory does not expose per-codec MediaFormat configuration")
    }

    fun createOffer(onReady: (String) -> Unit, onError: (String) -> Unit) = createDescription(true, onReady, onError)
    fun createAnswer(onReady: (String) -> Unit, onError: (String) -> Unit) = createDescription(false, onReady, onError)

    fun hasPeerConnection(): Boolean = peer != null && !closed

    fun restartIceAndCreateOffer(onReady: (String) -> Unit, onError: (String) -> Unit) {
        val current = peer ?: return onError("PeerConnection has not been created")
        synchronized(lock) {
            if (iceRestartInProgress) return onError("ICE restart is already in progress")
            iceRestartInProgress = true
        }
        Log.w(TAG, "ICE_RESTART_STARTED: signalingState=${current.signalingState()} connectionState=${current.connectionState()}")
        current.restartIce()
        createDescription(true, { offer ->
            iceRestartInProgress = false
            onReady(offer)
        }, { error ->
            iceRestartInProgress = false
            onError(error)
        })
    }

    private fun createDescription(isOffer: Boolean, onReady: (String) -> Unit, onError: (String) -> Unit) {
        val current = peer ?: return onError("PeerConnection has not been created")
        val sdpObserver = object : SimpleSdpObserver() {
            override fun onCreateSuccess(description: SessionDescription?) {
                description ?: return onError("${if (isOffer) "Offer" else "Answer"} was empty")
                current.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        Log.d(TAG, "Local description set: ${description.type}; videoMLine=${description.description.contains("m=video")}")
                        logVideoTransceivers("local ${description.type}")
                        onReady(description.description)
                    }
                    override fun onSetFailure(error: String?) = onError(error ?: "Failed to set local description")
                }, description)
            }
            override fun onCreateFailure(error: String?) = onError(error ?: "Failed to create description")
        }
        if (isOffer) current.createOffer(sdpObserver, MediaConstraints()) else current.createAnswer(sdpObserver, MediaConstraints())
    }

    fun setRemoteOffer(sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) = setRemote(SessionDescription.Type.OFFER, sdp, onSuccess, onError)
    fun setRemoteAnswer(sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) = setRemote(SessionDescription.Type.ANSWER, sdp, onSuccess, onError)

    private fun setRemote(type: SessionDescription.Type, sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!SessionSecurityPolicy.validSdp(sdp)) return onError("Remote description failed validation")
        val current = peer ?: return onError("PeerConnection has not been created")
        val prior = current.remoteDescription
        if (prior?.type == type && prior.description == sdp) { Log.d(TAG, "Identical remote description ignored: $type"); onSuccess(); return }
        current.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                val queued = synchronized(lock) { remoteDescriptionSet = true; pendingCandidates.toList().also { pendingCandidates.clear() } }
                Log.d(TAG, "Remote description set: $type; applying ${queued.size} queued ICE candidates")
                logVideoTransceivers("remote $type")
                queued.forEach(::applyCandidate); onSuccess()
            }
            override fun onSetFailure(error: String?) = onError(error ?: "Failed to set remote $type")
        }, SessionDescription(type, sdp))
    }

    fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        if (!SessionSecurityPolicy.validIce(candidate, sdpMid, sdpMLineIndex)) { Log.w(TAG, "ICE candidate rejected by validation"); return }
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        synchronized(lock) {
            if (!remoteDescriptionSet) {
                if (pendingCandidates.size >= SessionSecurityPolicy.MAX_PENDING_ICE) { Log.w(TAG, "ICE candidate queue limit reached"); return }
                pendingCandidates += ice; Log.d(TAG, "ICE candidate queued: mid=$sdpMid mLine=$sdpMLineIndex pending=${pendingCandidates.size}"); return
            }
        }
        applyCandidate(ice)
    }

    private fun applyCandidate(candidate: IceCandidate) {
        val added = peer?.addIceCandidate(candidate) == true
        Log.d(TAG, "ICE candidate applied: success=$added mid=${candidate.sdpMid} mLine=${candidate.sdpMLineIndex}")
    }

    fun sendControlMessage(message: String, realtimeAnalog: Boolean = false): Boolean {
        val payload = message.toByteArray(Charsets.UTF_8)
        if (!SessionSecurityPolicy.validControlPayloadSize(payload.size)) {
            Log.w(TAG, "CONTROL_PAYLOAD_REJECTED: outbound bytes=${payload.size}")
            return false
        }
        val channel = if (realtimeAnalog) axisDataChannel else dataChannel
        if (channel?.state() != DataChannel.State.OPEN) {
            if (realtimeAnalog) axisSendFailures++ else controlSendFailures++
            Log.w(TAG, "CONTROL_SEND_FAILED: type=${if (realtimeAnalog) "axis" else "button"} state=${channel?.state()} failures=${if (realtimeAnalog) axisSendFailures else controlSendFailures}")
            recoverControllerChannels("send attempted while ${channel?.state()}")
            return false
        }
        val buffered = channel.bufferedAmount()
        if (realtimeAnalog && ControllerTransportPolicy.shouldDropAnalog(buffered)) {
            droppedAnalogPackets++
            controlBufferedBytes = buffered; analogQueueDepth = 1
            synchronized(lock) { pendingLatestAnalogMessage = message }
            Log.w(TAG, "CONTROL_BACKPRESSURE: channel=${channel.label()} bufferedBytes=$buffered action=DROP_STALE_ANALOG dropped=$droppedAnalogPackets")
            Log.w(TAG, "CONTROL_ANALOG_DROPPED: reason=backpressure total=$droppedAnalogPackets")
            return false
        }
        if (!realtimeAnalog && buffered >= ControllerTransportPolicy.MAX_ANALOG_BUFFERED_BYTES) {
            Log.w(TAG, "CONTROL_BACKPRESSURE: channel=${channel.label()} bufferedBytes=$buffered action=PRESERVE_DIGITAL")
        }
        val started = android.os.SystemClock.elapsedRealtimeNanos()
        val sent = channel.send(DataChannel.Buffer(ByteBuffer.wrap(payload), false))
        if (sent) {
            controlPacketsSent++
            lastControlSentMs = android.os.SystemClock.elapsedRealtime()
        } else {
            if (realtimeAnalog) axisSendFailures++ else controlSendFailures++
            Log.e(TAG, "CONTROL_SEND_FAILED: type=${if (realtimeAnalog) "axis" else "button"} open=true failures=${if (realtimeAnalog) axisSendFailures else controlSendFailures}")
            recoverControllerChannels("DataChannel.send returned false")
        }
        val sendMicros = (android.os.SystemClock.elapsedRealtimeNanos() - started) / 1_000L
        controlBufferedBytes = channel.bufferedAmount()
        if (realtimeAnalog) analogQueueDepth = if (controlBufferedBytes > 0L) 1 else 0
        else digitalQueueDepth = if (controlBufferedBytes > 0L) 1 else 0
        if (++axisSendLogCounter % 120 == 1) Log.d(TAG, "CONTROL_SEND_SUMMARY: packets=$axisSendLogCounter channel=${channel.label()} type=${message.substringBefore('|')} success=$sent sendMs=${sendMicros / 1000.0} bufferedBytes=${channel.bufferedAmount()}")
        return sent
    }

    fun logControllerTransportHealth(reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        fun age(timestamp: Long) = if (timestamp == 0L) "never" else "${now - timestamp}ms"
        val pendingAnalog = synchronized(lock) { pendingLatestAnalogMessage != null }
        Log.d(TAG, "CONTROLLER_TRANSPORT_HEALTH: reason=$reason sent=$controlPacketsSent received=$controlPacketsReceived buttonSendFailures=$controlSendFailures axisSendFailures=$axisSendFailures dispatchFailures=$controlDispatchFailures lastSentAge=${age(lastControlSentMs)} lastReceivedAge=${age(lastControlReceivedMs)} controlState=${dataChannel?.state()} axisState=${axisDataChannel?.state()} controlBuffered=${dataChannel?.bufferedAmount() ?: 0L} axisBuffered=${axisDataChannel?.bufferedAmount() ?: 0L} pendingLatestAnalog=$pendingAnalog ownsChannels=$ownsControllerChannels closed=$closed")
    }

    fun recoverControllerChannels(reason: String): Boolean {
        if (!ownsControllerChannels || closed || peer?.connectionState() != PeerConnection.PeerConnectionState.CONNECTED) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastChannelRecoveryMs < ControllerTransportPolicy.CHANNEL_RECOVERY_COOLDOWN_MS) return false
        val recoverControl = dataChannel?.state() != DataChannel.State.OPEN
        val recoverAxis = axisDataChannel?.state() != DataChannel.State.OPEN
        if (!recoverControl && !recoverAxis) return false
        lastChannelRecoveryMs = now
        Log.w(TAG, "CONTROLLER_CHANNEL_RECOVERY_STARTED: reason=$reason control=$recoverControl axis=$recoverAxis virtualDeviceUnaffected=true")
        val currentPeer = peer ?: return false
        if (recoverControl) registerDataChannel(currentPeer.createDataChannel(CONTROL_CHANNEL, DataChannel.Init().apply { ordered = true }), "recovery")
        if (recoverAxis) registerDataChannel(currentPeer.createDataChannel(AXIS_CHANNEL, DataChannel.Init().apply { ordered = false; maxRetransmits = 0 }), "recovery")
        return true
    }

    fun startScreenShare(permissionData: Intent, width: Int = 1280, height: Int = 720, fps: Int = 60, profile: String = "Auto") {
        val currentFactory = factory ?: error("WebRTC factory has not been initialized")
        val currentPeer = peer ?: error("PeerConnection has not been created")
        check(screenCapturer == null) { "Screen capture is already active" }
        lateinit var capturer: ScreenCapturerAndroid
        capturer = ScreenCapturerAndroid(permissionData, object : MediaProjection.Callback() {
            override fun onStop() {
                if (closed || screenCapturer !== capturer) return
                Log.w(TAG, "HOST_CAPTURE_STOPPED: Android ended the projection; fresh screen-sharing permission is required")
                onScreenCaptureStopped?.invoke()
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                if (closed || screenCapturer !== capturer) return
                val size = CaptureResizePolicy.target(width, height, adaptiveProfile, baseCaptureWidth, baseCaptureHeight) ?: return
                try {
                    // Resize the existing virtual display, never reuse a projection consent token.
                    // Keep the shared VideoSource/track so every player's sender remains attached.
                    capturer.changeCaptureFormat(size.first, size.second, baseCaptureFps)
                    screenSource?.adaptOutputFormat(size.first, size.second, baseCaptureFps)
                    baseCaptureWidth = size.first
                    baseCaptureHeight = size.second
                    updateDiagnostics { copy(captureResolution = "${size.first}×${size.second}") }
                    Log.d(TAG, "HOST_CAPTURE_RESIZED: source=${width}x$height capture=${size.first}x${size.second}")
                } catch (error: Exception) {
                    Log.e(TAG, "HOST_CAPTURE_RESIZE_FAILED", error)
                    onScreenCaptureStopped?.invoke()
                }
            }
        })
        screenCapturer = capturer
        textureHelper = SurfaceTextureHelper.create("DroidLinkScreenCapture", eglBase.eglBaseContext)
        screenSource = currentFactory.createVideoSource(true)
        screenSource!!.adaptOutputFormat(width, height, fps)
        val real = screenSource!!.capturerObserver
        var frames = 0
        lateinit var debug: ForwardFirstCapturerObserver
        debug = ForwardFirstCapturerObserver(real, { frame ->
            frames++
            captureWindowFrames++
            // Sampling the clock is sufficient for this five-second diagnostic window and
            // avoids a system-clock call on every captured frame.
            val now = if (frames == 1 || frames % 30 == 0) android.os.SystemClock.elapsedRealtime() else 0L
            if (captureWindowStartMs == 0L && now != 0L) {
                captureWindowStartMs = now; captureWindowFrames = 0
            }
            if (now != 0L && now - captureWindowStartMs >= 5_000L) {
                val captureFps = captureWindowFrames * 1_000.0 / (now - captureWindowStartMs)
                updateDiagnostics { copy(captureFps = captureFps) }
                Log.d(TAG, "VIDEO_CAPTURE_FPS: ${format(captureFps)}")
                Log.d(TAG, "CAPTURE_FORWARD_US: ${debug.forwardDurations.snapshotJson()} sampleEveryFrames=30 scope=local-source-forward excludes=encode+network+display")
                captureWindowStartMs = now; captureWindowFrames = 0
            }
            if (frames == 1) {
                Log.d(TAG, "First host video frame captured: ${frame.buffer.width}x${frame.buffer.height}")
                updateDiagnostics { copy(resolution = "${frame.buffer.width}×${frame.buffer.height}") }
            }
        }, { error -> Log.w(TAG, "OPTIONAL_CAPTURE_DIAGNOSTICS_FAILED: frame already forwarded", error) })
        screenCapturer!!.initialize(textureHelper, context.applicationContext, debug)
        screenTrack = currentFactory.createVideoTrack("DROIDLINK_SCREEN", screenSource)
        screenTrack!!.setEnabled(true)
        val sender = currentPeer.addTrack(screenTrack, listOf(VIDEO_STREAM_ID))
        check(sender != null) { "Failed to add screen video track to PeerConnection" }
        videoSender = sender
        adaptiveProfile = profile; baseCaptureWidth = width; baseCaptureHeight = height; baseCaptureFps = fps; adaptationLevel = 0; lastAdaptationMs = 0L
        resetVideoAdaptationEvidence()
        updateDiagnostics { copy(requestedCaptureFps = fps, captureResolution = "${width}×${height}", videoAdaptationLevel = 0) }
        configureVideoSender(sender, profile, fps)
        preferH264WithFallback()
        Log.d(TAG, "Host video sender created: senderId=${sender.id()} trackId=${sender.track()?.id()} enabled=${sender.track()?.enabled()}")
        logVideoTransceivers("screen track attached before offer")
        screenCapturer!!.startCapture(width, height, fps)
        Log.d(TAG, "Screen video track attached and capture requested: ${width}x$height@$fps")
        startPlaybackAudio(currentFactory, currentPeer)
    }

    private fun startPlaybackAudio(currentFactory: PeerConnectionFactory, currentPeer: PeerConnection) {
        val projection = screenCapturer?.mediaProjection
        if (projection == null) {
            val reason = "MediaProjection was unavailable after screen capture start"
            Log.e(TAG, "AUDIO_UNAVAILABLE_REASON: $reason"); onAudioStatus?.invoke(reason); return
        }
        audioStreaming.start(projection).onSuccess {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "false"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "false"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "false"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "false"))
            }
            localAudioSource = currentFactory.createAudioSource(constraints)
            localAudioTrack = currentFactory.createAudioTrack("DROIDLINK_GAME_AUDIO", localAudioSource).apply { setEnabled(true) }
            Log.d(TAG, "GAME_AUDIO_TRACK_CREATED: id=${localAudioTrack?.id()}")
            Log.d(TAG, "GAME_AUDIO_TRACK_ENABLED: ${localAudioTrack?.enabled()}")
            val sender = currentPeer.addTrack(localAudioTrack, listOf(AUDIO_STREAM_ID))
            if (sender == null) {
                val reason = "PeerConnection rejected local playback audio track"
                Log.e(TAG, "AUDIO_UNAVAILABLE_REASON: $reason"); onAudioStatus?.invoke(reason)
            } else {
                currentPeer.setAudioRecording(true)
                Log.d(TAG, "LOCAL_AUDIO_TRACK_ADDED: id=${localAudioTrack?.id()} sender=${sender.id()}")
                onAudioStatus?.invoke("GAME_AUDIO_CAPTURE_STARTING")
            }
        }.onFailure { onAudioStatus?.invoke(it.message ?: "Playback audio unavailable") }
    }

    private fun configureVideoSender(sender: RtpSender, profile: String, fps: Int) {
        val startBitrate = when (profile) { "Low Latency" -> 2_500_000; "Sharper Video" -> 10_000_000; else -> 3_500_000 }
        val maxBitrate = when (profile) { "Low Latency" -> 3_500_000; "Sharper Video" -> 18_000_000; else -> VideoQualityPolicy.autoTarget(fps, 0).maxBitrateBps }
        // Let the explicit per-sender policy reduce FPS before resolution. The
        // previous preference allowed WebRTC to downscale independently first.
        val degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
        val parameters = sender.parameters
        parameters.degradationPreference = degradationPreference
        parameters.encodings.forEach { encoding ->
            encoding.active = true
            encoding.minBitrateBps = 150_000
            encoding.maxBitrateBps = maxBitrate
            encoding.maxFramerate = fps
            encoding.scaleResolutionDownBy = 1.0
            encoding.bitratePriority = 2.0
        }
        val parametersSet = sender.setParameters(parameters)
        val bitrateSet = peer?.setBitrate(150_000, startBitrate, maxBitrate) == true
        configuredVideoMaxBitrateBps = maxBitrate
        degradationPreferenceName = degradationPreference.name
        videoAdaptationReason = "Full quality"
        updateDiagnostics {
            copy(
                targetVideoBitrateBps = maxBitrate.toLong(),
                videoAdaptationReason = videoAdaptationReason,
                degradationPreference = degradationPreferenceName
            )
        }
        Log.d(TAG, "VIDEO_SENDER_CONFIG: profile=$profile parametersSet=$parametersSet bitrateSet=$bitrateSet startBitrate=$startBitrate maxBitrate=$maxBitrate fps=$fps scale=1.0 degradation=$degradationPreferenceName dataChannelsUnchanged=true")
    }

    private fun adaptVideoIfNeeded(
        now: Long,
        encodedFps: Double?,
        averageEncodeTimeMs: Double?,
        qualityLimitationReason: String?,
        rttMs: Double?,
        jitterMs: Double?,
        recentLossPercent: Double?,
        availableSendBps: Double?
    ) {
        if (adaptiveProfile in setOf("Auto", "Balanced", "Sharper Video")) {
            val sharper = adaptiveProfile == "Sharper Video"
            val target = if (sharper) VideoQualityPolicy.sharperTarget(baseCaptureFps, adaptationLevel) else VideoQualityPolicy.autoTarget(baseCaptureFps, adaptationLevel)
            val pressure = VideoQualityPolicy.senderPressure(
                target = target,
                encodedFps = encodedFps,
                captureFps = diagnostics.captureFps,
                averageEncodeTimeMs = averageEncodeTimeMs,
                qualityLimitationReason = qualityLimitationReason,
                rttMs = rttMs,
                jitterMs = jitterMs,
                recentLossPercent = recentLossPercent,
                availableSendBps = availableSendBps
            )
            constrainedVideoSamples = if (pressure == VideoPressure.ENCODER || pressure == VideoPressure.BANDWIDTH || pressure == VideoPressure.SEVERE) constrainedVideoSamples + 1 else 0
            severeVideoSamples = if (pressure == VideoPressure.SEVERE) severeVideoSamples + 1 else 0
            healthyVideoSamples = if (pressure == VideoPressure.HEALTHY) healthyVideoSamples + 1 else 0
            val action = if (sharper) VideoQualityPolicy.sharperAction(adaptationLevel, constrainedVideoSamples, healthyVideoSamples, now - lastAdaptationMs)
                else VideoQualityPolicy.autoAction(adaptationLevel, constrainedVideoSamples, severeVideoSamples, healthyVideoSamples, now - lastAdaptationMs)
            Log.d(TAG, "VIDEO_ADAPTATION_EVIDENCE: profile=$adaptiveProfile level=$adaptationLevel pressure=$pressure constrainedSamples=$constrainedVideoSamples severeSamples=$severeVideoSamples healthySamples=$healthyVideoSamples action=$action qualityLimit=${qualityLimitationReason ?: "unavailable"}")
            when (action) {
                VideoAdaptationAction.DEGRADE -> applyVideoAdaptation(adaptationLevel + 1, now, "sustained ${pressure.name.lowercase()} pressure")
                VideoAdaptationAction.RECOVER -> applyVideoAdaptation(adaptationLevel - 1, now, "45 seconds of healthy measurements")
                VideoAdaptationAction.HOLD -> Unit
            }
            return
        }
        if (adaptiveProfile != "Low Latency") return
        val target = VideoQualityPolicy.lowLatencyTarget(baseCaptureFps, adaptationLevel)
        val pressure = VideoQualityPolicy.senderPressure(
            target = target,
            encodedFps = encodedFps,
            captureFps = diagnostics.captureFps,
            averageEncodeTimeMs = averageEncodeTimeMs,
            qualityLimitationReason = qualityLimitationReason,
            rttMs = rttMs,
            jitterMs = jitterMs,
            recentLossPercent = recentLossPercent,
            availableSendBps = availableSendBps
        )
        constrainedVideoSamples = if (pressure == VideoPressure.ENCODER || pressure == VideoPressure.BANDWIDTH || pressure == VideoPressure.SEVERE) constrainedVideoSamples + 1 else 0
        healthyVideoSamples = if (pressure == VideoPressure.HEALTHY) healthyVideoSamples + 1 else 0
        val action = VideoQualityPolicy.lowLatencyAction(adaptationLevel, constrainedVideoSamples, healthyVideoSamples, now - lastAdaptationMs)
        Log.d(TAG, "VIDEO_ADAPTATION_EVIDENCE: profile=LowLatency level=$adaptationLevel pressure=$pressure constrainedSamples=$constrainedVideoSamples healthySamples=$healthyVideoSamples action=$action qualityLimit=${qualityLimitationReason ?: "unavailable"} rawCaptureEncodeGapIgnored=true")
        when (action) {
            VideoAdaptationAction.DEGRADE -> applyVideoAdaptation(adaptationLevel + 1, now, "sustained ${pressure.name.lowercase()} pressure")
            VideoAdaptationAction.RECOVER -> applyVideoAdaptation(adaptationLevel - 1, now, "45 seconds of healthy measurements")
            VideoAdaptationAction.HOLD -> Unit
        }
    }

    private fun applyVideoAdaptation(level: Int, now: Long, reason: String) {
        val sender = videoSender ?: return
        val maxLevel = if (adaptiveProfile in setOf("Auto", "Balanced", "Sharper Video")) VideoQualityPolicy.MAX_AUTO_LEVEL else 3
        val nextLevel = level.coerceIn(0, maxLevel)
        val target = when (adaptiveProfile) {
            "Sharper Video" -> VideoQualityPolicy.sharperTarget(baseCaptureFps, nextLevel)
            "Auto", "Balanced" -> VideoQualityPolicy.autoTarget(baseCaptureFps, nextLevel)
            else -> VideoQualityPolicy.lowLatencyTarget(baseCaptureFps, nextLevel)
        }
        val degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
        val parameters = sender.parameters
        parameters.degradationPreference = degradationPreference
        // Capture is shared by every player. Adapt the individual sender, never
        // resize the shared capture source when only one remote network is weak.
        parameters.encodings.forEach {
            it.maxBitrateBps = linkCeiling(target.maxBitrateBps)
            it.maxFramerate = target.maxFps
            it.scaleResolutionDownBy = target.scaleResolutionDownBy
        }
        lastAdaptationMs = now
        resetVideoAdaptationEvidence()
        if (!sender.setParameters(parameters)) {
            Log.w(TAG, "VIDEO_ADAPTATION_REJECTED: profile=$adaptiveProfile requestedLevel=$nextLevel")
            return
        }
        adaptationLevel = nextLevel
        configuredVideoMaxBitrateBps = target.maxBitrateBps
        degradationPreferenceName = degradationPreference.name
        videoAdaptationReason = reason
        updateDiagnostics {
            copy(
                videoAdaptationLevel = adaptationLevel,
                targetVideoBitrateBps = target.maxBitrateBps.toLong(),
                videoAdaptationReason = reason,
                degradationPreference = degradationPreferenceName
            )
        }
        Log.w(TAG, "VIDEO_ADAPTATION: profile=$adaptiveProfile level=$adaptationLevel fps=${target.maxFps} maxBitrate=${target.maxBitrateBps} senderScale=${target.scaleResolutionDownBy} degradation=$degradationPreferenceName reason=$reason")
    }

    private fun resetVideoAdaptationEvidence() {
        constrainedVideoSamples = 0
        severeVideoSamples = 0
        healthyVideoSamples = 0
    }

    private fun preferH264WithFallback() {
        val codecs = factory?.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO)?.codecs.orEmpty()
        val ordered = codecs.sortedBy { if (it.name.equals("H264", ignoreCase = true)) 0 else 1 }
        val transceiver = peer?.transceivers?.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }
        val result = if (transceiver != null && ordered.isNotEmpty()) transceiver.setCodecPreferences(ordered) else null
        Log.d(TAG, "Video codec preference: H264-first with fallback; supported=${ordered.joinToString { it.name }} result=${result?.isSuccess}")
    }

    private fun logVideoTransceivers(stage: String) {
        val video = peer?.transceivers?.filter { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }.orEmpty()
        Log.d(TAG, "Video transceivers at $stage: count=${video.size}")
        video.forEachIndexed { index, transceiver ->
            Log.d(TAG, "Video transceiver[$index]: mid=${transceiver.mid} direction=${transceiver.direction} currentDirection=${transceiver.currentDirection} senderTrack=${transceiver.sender.track()?.id()} receiverTrack=${transceiver.receiver.track()?.id()}")
        }
    }

    fun setGameAudioEnabled(enabled: Boolean) {
        localAudioTrack?.setEnabled(enabled)
        remoteGameAudioTrack?.setEnabled(enabled)
        peer?.setAudioPlayout(enabled)
        Log.d(TAG, "GAME_AUDIO_USER_ENABLED: $enabled")
    }

    fun setGameAudioVolume(volume: Float) {
        gameAudioVolume = volume.coerceIn(0f, 1f)
        remoteGameAudioTrack?.setVolume(gameAudioVolume.toDouble())
    }

    fun closePeerConnectionPreservingLocalMedia() {
        attempts.invalidate()
        Log.d(TAG, "Closing PeerConnection while preserving shared host capture")
        onControlMessageReceived = null
        onConnectionStateChanged = null
        onRemoteVideoTrack = null
        onIceCandidateReady = null
        onDiagnostics = null
        onAudioStatus = null
        onScreenCaptureStopped = null
        onDataChannelStateChanged = null
        onIceGatheringStateChanged = null
        onVoiceSignal = null; onVoiceChannel = null
        detachGameLevelSink()
        statsHandler?.removeCallbacksAndMessages(null)
        statsThread?.quitSafely()
        statsHandler = null
        statsThread = null
        dropVoiceChannel()
        try { dataChannel?.unregisterObserver(); dataChannel?.close(); dataChannel?.dispose() } catch (_: Exception) {}
        try { axisDataChannel?.unregisterObserver(); axisDataChannel?.close(); axisDataChannel?.dispose() } catch (_: Exception) {}
        try { peer?.close(); peer?.dispose() } catch (_: Exception) {}
        dataChannel = null
        axisDataChannel = null
        peer = null
        videoSender = null
        remoteVideoTrack = null
        remoteGameAudioTrack = null
        ownsControllerChannels = false
        lastChannelRecoveryMs = 0L
        controlSendFailures = 0L
        axisSendFailures = 0L
        synchronized(lock) {
            pendingCandidates.clear()
            pendingLatestAnalogMessage = null
            remoteDescriptionSet = false
            iceRestartInProgress = false
            relayCandidatesGathered = 0
        }
        diagnostics = BetaDiagnostics()
        lastStatsTimestampMs = 0L
        stagnantDecodeIntervals = 0
        adaptationLevel = 0
        resetVideoAdaptationEvidence()
        Log.d(TAG, "PeerConnection cleanup complete; local capture retained=${screenTrack != null}")
    }

    fun close() {
        if (closed) return
        closed = true; attempts.invalidate(); Log.d(TAG, "Closing WebRTC session")
        // Break Activity callback references before native close/dispose can emit late events.
        onControlMessageReceived = null
        onConnectionStateChanged = null
        onRemoteVideoTrack = null
        onIceCandidateReady = null
        onDiagnostics = null
        onAudioStatus = null
        onDataChannelStateChanged = null
        onIceGatheringStateChanged = null
        onVoiceSignal = null; onVoiceChannel = null
        detachGameLevelSink()
        statsHandler?.removeCallbacksAndMessages(null)
        statsThread?.quitSafely()
        statsHandler = null; statsThread = null
        try { screenCapturer?.stopCapture() } catch (_: Exception) {}
        try { screenCapturer?.dispose() } catch (_: Exception) {}
        try { textureHelper?.dispose() } catch (_: Exception) {}
        try { screenTrack?.dispose() } catch (_: Exception) {}
        try { screenSource?.dispose() } catch (_: Exception) {}
        audioStreaming.stop()
        try { localAudioTrack?.dispose() } catch (_: Exception) {}
        try { localAudioSource?.dispose() } catch (_: Exception) {}
        dropVoiceChannel()
        try { dataChannel?.unregisterObserver(); dataChannel?.close(); dataChannel?.dispose() } catch (_: Exception) {}
        try { axisDataChannel?.unregisterObserver(); axisDataChannel?.close(); axisDataChannel?.dispose() } catch (_: Exception) {}
        try { peer?.close(); peer?.dispose() } catch (_: Exception) {}
        if (ownsFactory) try { factory?.dispose() } catch (_: Exception) {}
        if (ownsFactory) try { audioDeviceModule?.release() } catch (_: Exception) {}
        screenCapturer = null; textureHelper = null; screenTrack = null; screenSource = null; videoSender = null
        remoteVideoTrack = null; remoteGameAudioTrack = null; localAudioTrack = null; localAudioSource = null
        audioDeviceModule = null; dataChannel = null; axisDataChannel = null; peer = null; factory = null; ownsFactory = true
        ownsControllerChannels = false; lastChannelRecoveryMs = 0L; controlSendFailures = 0L; axisSendFailures = 0L
        synchronized(lock) {
            pendingCandidates.clear()
            pendingLatestAnalogMessage = null
            remoteDescriptionSet = false
            iceRestartInProgress = false
            relayCandidatesGathered = 0
        }
        diagnostics = BetaDiagnostics()
        lastStatsTimestampMs = 0L; lastBytesSent = 0L; lastBytesReceived = 0L; lastFramesDecoded = 0L; lastFramesEncoded = 0L
        lastFramesCaptured = 0L; lastFramesReceived = 0L; lastFramesRendered = 0L; stagnantDecodeIntervals = 0
        lastTotalCaptureDelaySeconds = 0.0; lastTotalEncodeTimeSeconds = 0.0; lastTotalDecodeTimeSeconds = 0.0
        lastJitterBufferDelaySeconds = 0.0; lastJitterBufferTargetDelaySeconds = 0.0; lastJitterBufferMinimumDelaySeconds = 0.0
        lastJitterBufferEmittedCount = 0L; lastJitterBufferIntervalMs = null; observedJitterBufferMinMs = null; observedJitterBufferMaxMs = null
        lastAudioBytesSent = 0L; lastAudioBytesReceived = 0L; captureWindowStartMs = 0L; captureWindowFrames = 0
        gameAudioSendConfirmed = false; gameAudioReceiveConfirmed = false
        adaptationLevel = 0; lastAdaptationMs = 0L; lastPacketsLost = 0L; lastVideoPackets = 0L; lastFramesDropped = 0L
        configuredVideoMaxBitrateBps = 0; videoAdaptationReason = "Full quality"; degradationPreferenceName = "Unavailable"
        resetVideoAdaptationEvidence()
        axisSendLogCounter = 0; axisReceiveLogCounter = 0
        controlPacketsSent = 0L; controlPacketsReceived = 0L; lastControlSentMs = 0L; lastControlReceivedMs = 0L
        droppedAnalogPackets = 0L
        controlBufferedBytes = 0L; digitalQueueDepth = 0; analogQueueDepth = 0; lastBufferedAmountLogMs = 0L
    }

    fun release() { close(); try { eglBase.release() } catch (_: Exception) {} }
    private fun candidateType(sdp: String) = Regex(" typ (\\w+)").find(sdp)?.groupValues?.get(1) ?: "unknown"

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
