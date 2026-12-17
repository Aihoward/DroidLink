package com.droidlink.app

import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Debug-only same-device RTP experiment. Call start/sample/stop from one background executor. */
class LocalVideoLoopback(private val factory: PeerConnectionFactory, private val startBitrateBps: Int? = null,
    private val decodedSink: VideoSink? = null) {
    private val peers = arrayOfNulls<PeerConnection>(2)
    private val queued = arrayOf(mutableListOf<IceCandidate>(), mutableListOf())
    private var ready = false
    private val connected = CountDownLatch(1)
    val decoded = AtomicInteger()
    private val sinkIntervals = LatencyWindow(2048)
    private var previousSinkNs = 0L
    private var maxSinkIntervalUs = 0L
    private val samples = JSONArray()

    fun start(track: VideoTrack) {
        for (side in 0..1) {
            peers[side] = factory.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()), observer(side))
                ?: error("Local peer creation failed")
        }
        val sender = peers[0]!!.addTrack(track, listOf("ghost-local-video")) ?: error("Video sender missing")
        val parameters = sender.parameters
        parameters.encodings.forEach { it.maxFramerate = 60; it.maxBitrateBps = 3_500_000 }
        check(sender.setParameters(parameters)) { "Local sender settings rejected" }
        startBitrateBps?.let {
            check(peers[0]!!.setBitrate(150_000, it, 3_500_000)) { "Local start bitrate rejected" }
        }
        val codecs = factory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs
        peers[0]!!.transceivers.first().setCodecPreferences(codecs.sortedBy { if (it.name.equals("H264", true)) 0 else 1 })
        val offer = description(peers[0]!!, true)
        setDescription(peers[0]!!, offer, true); setDescription(peers[1]!!, offer, false)
        val answer = description(peers[1]!!, false)
        setDescription(peers[1]!!, answer, true); setDescription(peers[0]!!, answer, false)
        // No Java lock held across native calls: candidate callbacks can run concurrently.
        val pending = synchronized(queued) { ready = true; queued.map { it.toList() } }
        for (i in 0..1) pending[i].forEach { peers[i]!!.addIceCandidate(it) }
        check(connected.await(10, TimeUnit.SECONDS)) { "Local ICE timeout" }
    }

    fun sample(elapsedMs: Long) {
        samples.put(JSONObject().apply {
            put("elapsedMs", elapsedMs)
            put("sender", stats(peers[0], "outbound-rtp"))
            put("receiver", stats(peers[1], "inbound-rtp"))
            put("decodedSinkFrames", decoded.get())
        })
    }

    fun stopAndReport(elapsedMs: Long): JSONObject {
        try {
            sample(elapsedMs)
            return snapshotReport()
        } finally { peers.forEach { it?.dispose() } }
    }

    fun snapshotReport(): JSONObject = JSONObject().apply {
                put("mode", "same-device-local-ICE-no-STUN-no-TURN")
                put("senderStartBitrateBps", startBitrateBps ?: JSONObject.NULL)
                put("decodedSinkFrames", decoded.get()); put("samples", samples)
                put("decodedSinkIntervalUs", JSONObject(sinkIntervals.snapshotJson()))
                put("maxDecodedSinkIntervalUs", maxSinkIntervalUs)
                put("excludes", "internet,remote-device,game,input-to-screen,renderer,display")
    }

    private fun stats(peer: PeerConnection?, type: String): JSONObject {
        if (peer == null) return JSONObject().put("status", "unavailable")
        val done = CountDownLatch(1)
        var result = JSONObject().put("status", "no-video-stats")
        peer.getStats { report ->
            try {
                val video = report.statsMap.values.firstOrNull {
                    it.type == type && (it.members["kind"] == "video" || it.members["mediaType"] == "video")
                }
                if (video != null) {
                    result = JSONObject().put("status", "available")
                    // Whitelist: never export SDP, ICE addresses, room data or unrestricted stats.
                    for (key in listOf("framesEncoded", "framesDecoded", "framesSent", "framesReceived", "framesDropped",
                        "frameWidth", "frameHeight", "framesPerSecond", "bytesSent", "bytesReceived", "packetsSent", "packetsReceived", "packetsLost", "totalPacketSendDelay",
                        "totalEncodeTime", "totalDecodeTime", "totalProcessingDelay", "jitterBufferDelay",
                        "jitterBufferTargetDelay", "jitterBufferMinimumDelay", "jitterBufferEmittedCount", "jitter",
                        "keyFramesEncoded", "keyFramesDecoded", "nackCount", "pliCount")) {
                        val value = video.members[key] as? Number
                        if (value != null && value.toDouble().isFinite()) result.put(key, value)
                    }
                    for (key in listOf("encoderImplementation", "decoderImplementation", "qualityLimitationReason")) {
                        (video.members[key] as? String)?.let { result.put(key, it) }
                    }
                    val codec = report.statsMap[video.members["codecId"] as? String]
                    (codec?.members?.get("mimeType") as? String)?.let { result.put("mimeType", it) }
                }
            } finally { done.countDown() }
        }
        return if (done.await(3, TimeUnit.SECONDS)) result else JSONObject().put("status", "stats-timeout")
    }

    private fun observer(side: Int) = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            val target = synchronized(queued) {
                if (ready) peers[1 - side] else { queued[1 - side].add(candidate); null }
            }
            target?.addIceCandidate(candidate)
        }
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            if (side == 1 && (state == PeerConnection.IceConnectionState.CONNECTED || state == PeerConnection.IceConnectionState.COMPLETED)) connected.countDown()
        }
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
            (receiver.track() as? VideoTrack)?.addSink { frame ->
                val now = System.nanoTime()
                synchronized(sinkIntervals) {
                    if (previousSinkNs != 0L) {
                        val duration = (now - previousSinkNs) / 1000
                        sinkIntervals.recordMicros(duration)
                        maxSinkIntervalUs = maxOf(maxSinkIntervalUs, duration)
                    }
                    previousSinkNs = now
                }
                decoded.incrementAndGet()
                decodedSink?.onFrame(frame)
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionReceivingChange(value: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(values: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private fun description(peer: PeerConnection, offer: Boolean): SessionDescription {
        val done = CountDownLatch(1)
        var result: SessionDescription? = null
        val observer = object : SdpObserver {
            override fun onCreateSuccess(value: SessionDescription) { result = value; done.countDown() }
            override fun onCreateFailure(error: String) { done.countDown() }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String) = Unit
        }
        if (offer) peer.createOffer(observer, MediaConstraints()) else peer.createAnswer(observer, MediaConstraints())
        check(done.await(5, TimeUnit.SECONDS)) { "Local SDP creation timeout" }
        return requireNotNull(result) { "Local SDP creation failed" }
    }

    private fun setDescription(peer: PeerConnection, value: SessionDescription, local: Boolean) {
        val done = CountDownLatch(1)
        var failure: String? = null
        val observer = object : SdpObserver {
            override fun onSetSuccess() { done.countDown() }
            override fun onSetFailure(error: String) { failure = error; done.countDown() }
            override fun onCreateSuccess(value: SessionDescription) = Unit
            override fun onCreateFailure(error: String) = Unit
        }
        if (local) peer.setLocalDescription(observer, value) else peer.setRemoteDescription(observer, value)
        check(done.await(5, TimeUnit.SECONDS)) { "Local SDP set timeout" }
        check(failure == null) { "Local SDP rejected" }
    }
}
