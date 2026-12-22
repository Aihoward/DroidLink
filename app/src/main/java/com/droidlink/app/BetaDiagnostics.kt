package com.droidlink.app

data class BetaDiagnostics(
    val statsUpdatedAtMs: Long = 0L,
    val connectionState: String = "IDLE",
    val connectionStateChangedAtMs: Long = 0L,
    val iceState: String = "NEW",
    val route: String = "Unknown",
    val candidatePair: String = "Not selected",
    val rttMs: Double? = null,
    val resolution: String = "—",
    val captureResolution: String = "Unavailable",
    val encodedResolution: String = "Unavailable",
    val decodedResolution: String = "Unavailable",
    val renderedResolution: String = "Unavailable",
    val fps: Double? = null,
    val videoBitrateBps: Long? = null,
    val targetVideoBitrateBps: Long? = null,
    val recentPacketLossPercent: Double? = null,
    val packetLoss: Long = 0L,
    val jitterMs: Double? = null,
    val framesEncoded: Long = 0L,
    val framesReceived: Long = 0L,
    val framesDecoded: Long = 0L,
    val hasDecodedFrameCounter: Boolean = false,
    val framesRendered: Long? = null,
    val packetsReceived: Long = 0L,
    val framesDropped: Long = 0L,
    val captureFps: Double? = null,
    val requestedCaptureFps: Int? = null,
    val videoAdaptationLevel: Int = 0,
    val encodeFps: Double? = null,
    val receiveFps: Double? = null,
    val decodeFps: Double? = null,
    val renderFps: Double? = null,
    val availableOutgoingBitrateBps: Long? = null,
    val averageEncodeTimeMs: Double? = null,
    val averageDecodeTimeMs: Double? = null,
    val captureLatencyMs: Double? = null,
    val videoJitterBufferMs: Double? = null,
    val videoJitterBufferTargetMs: Double? = null,
    val videoJitterBufferMinimumMs: Double? = null,
    val videoJitterBufferObservedMinMs: Double? = null,
    val videoJitterBufferObservedMaxMs: Double? = null,
    val videoJitterBufferTrend: String = "Unavailable",
    val renderLatencyMs: Double? = null,
    /** Sum of the timing components this device can see (sender: capture+encode; receiver: jitter+decode) plus RTT/2. Partial; not frame age or input-to-photon. */
    val partialVideoPathEstimateMs: Double? = null,
    val encoderQueueDepth: Int? = null,
    val decoderQueueDepth: Int? = null,
    val renderQueueDepth: Int? = null,
    val encoderImplementation: String = "Unavailable",
    val decoderImplementation: String = "Unavailable",
    val selectedVideoCodec: String = "Unavailable",
    val codecQualityLimitationReason: String = "Unavailable",
    val videoAdaptationReason: String = "Full quality",
    val degradationPreference: String = "Unavailable",
    val videoBottleneck: String = "UNKNOWN",
    val gameAudioPacketsSent: Long = 0L,
    val gameAudioBytesSent: Long = 0L,
    val gameAudioPacketsReceived: Long = 0L,
    val gameAudioBytesReceived: Long = 0L,
    val audioJitterBufferMs: Double? = null,
    val audioJitterBufferTargetMs: Double? = null,
    val audioJitterBufferMinimumMs: Double? = null,
    val audioConcealedSamples: Long = 0L,
    val audioConcealmentEvents: Long = 0L,
    val audioPlayoutDelayMs: Double? = null,
    val audioOutputRoute: String = "Unavailable",
    val audioTrackState: String = "Not started",
    val audioUnderruns: Long? = null,
    val avSyncMode: String = "Independent gaming playout",
    val controllerPacketsPerSecond: Double = 0.0,
    val lastControllerLatencyMs: Long? = null,
    val averageControllerLatencyMs: Long? = null,
    val maxControllerLatencyMs: Long? = null,
    val controllerP95LatencyMs: Long? = null,
    val controllerP50LatencyMs: Long? = null,
    val controllerPacketAgeMs: Long? = null,
    val averageControllerPacketAgeMs: Long? = null,
    val digitalQueueDepth: Int = 0,
    val analogQueueDepth: Int = 0,
    val controlBufferedBytes: Long = 0L,
    val droppedStaleAnalogPackets: Long = 0L,
    val duplicateControlPacketsDropped: Long = 0L,
    val outOfOrderControlPacketsDropped: Long = 0L,
    val player2Status: String = "Not active",
    val player2Classification: String = "Unknown",
    val localPhysicalControllerStatus: String = "Not detected",
    val remoteControllerTransportStatus: String = "Not connected",
    val hostVirtualControllerStatus: String = "Not evaluated"
    ,val activeNetworkTransport: String = "Unknown"
    ,val internetValidated: Boolean? = null
    ,val networkRecoveryStatus: String = "Not needed"
    ,val iceRestartAttempts: Int = 0
    ,val relayCandidatesGathered: Int = 0
)

object VideoStatsPolicy {
    fun ratePerSecond(current: Long, previous: Long, elapsedMs: Long): Double? =
        if (elapsedMs <= 0L || current < previous) null else (current - previous) * 1_000.0 / elapsedMs

    fun bitrateBps(currentBytes: Long, previousBytes: Long, elapsedMs: Long): Long? =
        ratePerSecond(currentBytes, previousBytes, elapsedMs)?.times(8.0)?.toLong()

    fun intervalPacketLossPercent(
        currentLost: Long,
        previousLost: Long,
        currentPackets: Long,
        previousPackets: Long,
        packetCountIncludesLost: Boolean = false
    ): Double? {
        val lostDelta = currentLost - previousLost
        val packetDelta = currentPackets - previousPackets
        val denominator = packetDelta + if (packetCountIncludesLost) 0L else lostDelta
        return if (lostDelta < 0L || packetDelta <= 0L || denominator <= 0L) null else lostDelta * 100.0 / denominator
    }

    fun intervalAverageMs(currentSeconds: Double, previousSeconds: Double, currentCount: Long, previousCount: Long): Double? {
        val countDelta = currentCount - previousCount
        val delayDelta = currentSeconds - previousSeconds
        return if (countDelta <= 0L || delayDelta < 0.0) null else delayDelta * 1_000.0 / countDelta
    }

    fun trend(currentMs: Double?, previousMs: Double?, thresholdMs: Double = 10.0): String = when {
        currentMs == null || previousMs == null -> "WARMING UP"
        currentMs > previousMs + thresholdMs -> "RISING"
        currentMs < previousMs - thresholdMs -> "FALLING"
        else -> "STABLE"
    }

    fun decoderLimited(
        receivedFps: Double?,
        decodedFps: Double?,
        averageDecodeTimeMs: Double?,
        droppedFramesDelta: Long
    ): Boolean {
        if (receivedFps == null || decodedFps == null || receivedFps < 1.0) return false
        val frameBudgetMs = 1_000.0 / receivedFps
        val decodeTimePressure = averageDecodeTimeMs != null && averageDecodeTimeMs >= frameBudgetMs * 0.85
        val decodeThroughputPressure = receivedFps >= 15.0 && decodedFps < receivedFps * 0.82 && droppedFramesDelta > 0L
        return decodeTimePressure || decodeThroughputPressure
    }
}

enum class VideoPressure { HEALTHY, ENCODER, BANDWIDTH, SEVERE, UNKNOWN }
enum class VideoAdaptationAction { HOLD, DEGRADE, RECOVER }

data class VideoAdaptationTarget(
    val maxBitrateBps: Int,
    val maxFps: Int,
    val scaleResolutionDownBy: Double,
    val minimumHealthyBandwidthBps: Double
)

object VideoQualityPolicy {
    const val MAX_AUTO_LEVEL = 4

    fun sharperTarget(baseFps: Int, level: Int): VideoAdaptationTarget = when (level.coerceIn(0, 4)) {
        0 -> VideoAdaptationTarget(18_000_000, baseFps, 1.0, 10_000_000.0)
        1 -> VideoAdaptationTarget(14_000_000, minOf(baseFps, 45), 1.0, 8_000_000.0)
        2 -> VideoAdaptationTarget(10_000_000, minOf(baseFps, 30), 1.0, 6_000_000.0)
        3 -> VideoAdaptationTarget(6_000_000, minOf(baseFps, 30), 1.5, 3_500_000.0)
        else -> VideoAdaptationTarget(3_500_000, minOf(baseFps, 30), 2.25, 1_500_000.0)
    }

    fun sharperAction(level: Int, constrained: Int, healthy: Int, elapsedMs: Long): VideoAdaptationAction = when {
        level < 4 && constrained >= 3 && elapsedMs >= 15_000L -> VideoAdaptationAction.DEGRADE
        level > 0 && healthy >= 9 && elapsedMs >= 45_000L -> VideoAdaptationAction.RECOVER
        else -> VideoAdaptationAction.HOLD
    }

    fun autoTarget(baseFps: Int, level: Int): VideoAdaptationTarget = when (level.coerceIn(0, MAX_AUTO_LEVEL)) {
        0 -> VideoAdaptationTarget(8_000_000, baseFps, 1.0, 5_000_000.0)
        1 -> VideoAdaptationTarget(6_000_000, minOf(baseFps, 45), 1.0, 3_500_000.0)
        2 -> VideoAdaptationTarget(4_500_000, minOf(baseFps, 30), 1.0, 2_500_000.0)
        3 -> VideoAdaptationTarget(3_000_000, minOf(baseFps, 30), 4.0 / 3.0, 1_750_000.0)
        else -> VideoAdaptationTarget(1_800_000, minOf(baseFps, 30), 2.0, 1_200_000.0)
    }

    fun lowLatencyTarget(baseFps: Int, level: Int): VideoAdaptationTarget = when (level.coerceIn(0, 3)) {
        0 -> VideoAdaptationTarget(3_500_000, baseFps, 1.0, 3_000_000.0)
        1 -> VideoAdaptationTarget(2_750_000, minOf(baseFps, 45), 1.0, 2_250_000.0)
        2 -> VideoAdaptationTarget(2_000_000, minOf(baseFps, 30), 1.0, 1_600_000.0)
        else -> VideoAdaptationTarget(1_500_000, minOf(baseFps, 30), 1.5, 1_100_000.0)
    }

    fun senderPressure(
        target: VideoAdaptationTarget,
        encodedFps: Double?,
        captureFps: Double?,
        averageEncodeTimeMs: Double?,
        qualityLimitationReason: String?,
        @Suppress("UNUSED_PARAMETER") rttMs: Double?,
        jitterMs: Double?,
        recentLossPercent: Double?,
        availableSendBps: Double?
    ): VideoPressure {
        val reason = qualityLimitationReason?.lowercase()
        // Absolute RTT includes distance and relay routing. Lowering resolution
        // cannot fix that, and used to keep otherwise healthy WAN video blurry.
        val severe = (recentLossPercent ?: 0.0) >= 8.0 ||
            (jitterMs ?: 0.0) >= 60.0 || (availableSendBps != null && availableSendBps < 2_000_000.0)
        if (severe) return VideoPressure.SEVERE
        if (reason == "bandwidth" || (recentLossPercent ?: 0.0) >= 3.0 ||
            (jitterMs ?: 0.0) >= 30.0 || (availableSendBps != null && availableSendBps < target.minimumHealthyBandwidthBps)
        ) return VideoPressure.BANDWIDTH

        val frameBudgetMs = 1_000.0 / target.maxFps.coerceAtLeast(1)
        val encoderTimePressure = averageEncodeTimeMs != null && averageEncodeTimeMs >= frameBudgetMs * 0.85
        val encoderFpsPressure = encodedFps != null && captureFps != null &&
            captureFps >= target.maxFps * 0.85 && encodedFps < target.maxFps * 0.72
        if (reason == "cpu" || encoderTimePressure || encoderFpsPressure) return VideoPressure.ENCODER

        val fpsHealthy = encodedFps == null || encodedFps >= target.maxFps * 0.82
        val encodeHealthy = averageEncodeTimeMs == null || averageEncodeTimeMs < frameBudgetMs * 0.70
        val networkHealthy = (recentLossPercent == null || recentLossPercent < 1.0) &&
            (jitterMs == null || jitterMs < 20.0) &&
            (availableSendBps == null || availableSendBps >= target.minimumHealthyBandwidthBps)
        return if ((reason == null || reason == "none") && fpsHealthy && encodeHealthy && networkHealthy) {
            VideoPressure.HEALTHY
        } else {
            VideoPressure.UNKNOWN
        }
    }

    fun autoAction(
        level: Int,
        constrainedSamples: Int,
        severeSamples: Int,
        healthySamples: Int,
        millisecondsSinceChange: Long
    ): VideoAdaptationAction = when {
        level < 2 && severeSamples >= 2 && millisecondsSinceChange >= 10_000L -> VideoAdaptationAction.DEGRADE
        level < 2 && constrainedSamples >= 3 && millisecondsSinceChange >= 15_000L -> VideoAdaptationAction.DEGRADE
        level in 2 until MAX_AUTO_LEVEL && severeSamples >= 3 && millisecondsSinceChange >= 15_000L -> VideoAdaptationAction.DEGRADE
        level > 0 && healthySamples >= 9 && millisecondsSinceChange >= 45_000L -> VideoAdaptationAction.RECOVER
        else -> VideoAdaptationAction.HOLD
    }

    fun lowLatencyAction(
        level: Int,
        constrainedSamples: Int,
        healthySamples: Int,
        millisecondsSinceChange: Long
    ): VideoAdaptationAction = when {
        level < 3 && constrainedSamples >= 3 && millisecondsSinceChange >= 15_000L -> VideoAdaptationAction.DEGRADE
        level > 0 && healthySamples >= 9 && millisecondsSinceChange >= 45_000L -> VideoAdaptationAction.RECOVER
        else -> VideoAdaptationAction.HOLD
    }
}

object StreamingLatencyPolicy {
    const val RECEIVE_PLAYOUT_MAX_MS = 60
    const val RECEIVE_MIN_DECODE_PACING_MS = 4
    // Pinned M144 uses this as a catch-up threshold, not a hard frame-queue cap.
    const val RECEIVE_MAX_DECODE_QUEUE_FRAMES = 1
    const val RECEIVE_FIELD_TRIALS =
        "WebRTC-ForcePlayoutDelay/min_ms:0,max_ms:60/" +
            "WebRTC-ZeroPlayoutDelay/min_pacing:4ms,max_decode_queue_size:1/"
}

object StreamingPresetPolicy {
    val supported = listOf("Auto", "Low Latency", "Balanced", "Sharper Video")

    fun normalize(saved: String?): String = saved?.takeIf(supported::contains) ?: "Auto"

    /** User-facing name. Stored keys stay stable so saved settings and peers are unaffected. */
    fun label(key: String): String = key

    fun captureSize(width: Int, height: Int, profile: String): Pair<Int, Int> {
        val w = width.coerceAtLeast(2)
        val h = height.coerceAtLeast(2)
        val longEdge = if (profile == "Sharper Video") 1920.0 else 1280.0
        val scale = minOf(1.0, longEdge / maxOf(w, h))
        return ((w * scale).toInt() / 2 * 2).coerceAtLeast(2) to
            ((h * scale).toInt() / 2 * 2).coerceAtLeast(2)
    }
}

object ControllerTransportPolicy {
    const val ANALOG_SEND_INTERVAL_MS = 10L
    const val ANALOG_HEARTBEAT_MS = 250L
    const val DIGITAL_RESYNC_RETRY_MS = 100L
    const val MAX_ANALOG_BUFFERED_BYTES = 1L * 1024L
    const val MAX_CAPTURE_BACKLOG_MS = 300L
    const val STALE_ANALOG_RTT_THRESHOLD_MS = MAX_CAPTURE_BACKLOG_MS // Legacy name; RTT is not packet residence time.
    const val CHANNEL_RECOVERY_COOLDOWN_MS = 2_000L
    const val HEALTH_INTERVAL_MS = 2_000L
    const val STALE_ACTIVE_INPUT_MS = 2_500L
    const val HEALTH_LOG_EVERY_TICKS = 15

    fun shouldDropAnalog(bufferedBytes: Long) = bufferedBytes >= MAX_ANALOG_BUFFERED_BYTES
    fun estimatedPacketAgeMs(captureMs: Long, roundTripMs: Long?) =
        captureMs.coerceAtLeast(0L) + ((roundTripMs ?: 0L).coerceAtLeast(0L) / 2L)

    /**
     * Timing from one ACK. The joiner's round trip runs from its send to the ACK's arrival, so it already
     * contains the host's inject time; that time is removed before halving for the network leg.
     * Assumes a symmetric network path; it is an estimate, not a measured one-way or input-to-photon time.
     */
    data class AckTiming(val networkRttMs: Long, val packetAgeMs: Long, val controlPathMs: Long)

    fun ackTiming(captureMs: Long, roundTripMs: Long, injectMs: Long): AckTiming {
        val roundTrip = roundTripMs.coerceAtLeast(0L)
        val inject = injectMs.coerceIn(0L, roundTrip)
        val network = roundTrip - inject
        val age = captureMs.coerceAtLeast(0L) + network / 2L
        return AckTiming(network, age, age + inject)
    }

    fun shouldDropBackloggedAnalog(captureMs: Long, axes: FloatArray) =
        captureMs > MAX_CAPTURE_BACKLOG_MS && axes.any { it != 0f }
}
