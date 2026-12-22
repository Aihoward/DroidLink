package com.droidlink.app

/** Requires fresh inbound evidence; an unchanged menu and stale/missing RTC statistics are not freezes. */
class VideoRecoveryPolicy {
    companion object {
        const val STALL_MS = 10_000L
        const val MAX_SAMPLE_GAP_MS = 9_000L
        const val JOIN_TIMEOUT_MS = 45_000L
        const val AUTO_REJOIN_DELAY_MS = 3_000L
        fun rendererStalled(now: Long, lastFrame: Long, lastInput: Long): Boolean =
            lastFrame > 0L && lastInput > lastFrame &&
                now - lastFrame >= STALL_MS && now >= lastInput && now - lastInput <= 8_000L
    }

    private var previous: BetaDiagnostics? = null
    private var stalledSince: Long? = null
    private var played = false
    private var sawTraffic = false

    fun reset() {
        previous = null
        stalledSince = null
        played = false
        sawTraffic = false
    }

    fun observe(sample: BetaDiagnostics, activeInput: Boolean): Boolean {
        if (sample.connectionState != "CONNECTED" || !sample.hasDecodedFrameCounter) {
            previous = null
            stalledSince = null
            sawTraffic = false
            return false
        }
        val old = previous
        if (old != null && sample.statsUpdatedAtMs <= old.statsUpdatedAtMs) return false
        previous = sample
        if (sample.framesDecoded > 0L) played = true
        if (old == null || sample.statsUpdatedAtMs - old.statsUpdatedAtMs > MAX_SAMPLE_GAP_MS ||
            sample.framesDecoded < old.framesDecoded || sample.packetsReceived < old.packetsReceived ||
            sample.framesDecoded > old.framesDecoded) {
            stalledSince = null
            sawTraffic = false
            return false
        }
        val traffic = sample.packetsReceived > old.packetsReceived
        if (traffic) sawTraffic = true
        if (!traffic && !activeInput) {
            stalledSince = null
            sawTraffic = false
            return false
        }
        // For a no-packet stall require actual recent play/input; never recover
        // just because a static screen hasn't produced new frames.
        if (!played && !sawTraffic) return false
        val since = stalledSince ?: old.statsUpdatedAtMs.also { stalledSince = it }
        return sample.statsUpdatedAtMs - since >= STALL_MS
    }
}

/**
 * One automatic rejoin at a time. It becomes available again only after a full minute of
 * intervals in which video actually decoded, so a long session can recover more than once
 * while a connection that keeps failing still stops and asks the player.
 */
class AutoRejoinBudget {
    companion object { const val REARM_PLAYBACK_MS = 60_000L }

    private var available = true
    private var playedMs = 0L
    private var lastAt = 0L
    private var lastFrames = 0L

    /** The player started a new session. */
    fun reset() { available = true; peerReplaced() }

    /** Counters restart with a new peer. The budget itself is kept. */
    fun peerReplaced() { playedMs = 0L; lastAt = 0L; lastFrames = 0L }

    fun tryUse(): Boolean {
        if (!available) return false
        available = false
        playedMs = 0L
        return true
    }

    fun observe(sample: BetaDiagnostics) {
        if (sample.connectionState != "CONNECTED" || !sample.hasDecodedFrameCounter || sample.statsUpdatedAtMs <= lastAt) return
        val gap = sample.statsUpdatedAtMs - lastAt
        // A static screen adds no progress and removes none. Unmeasured gaps never count.
        if (lastAt > 0L && gap <= VideoRecoveryPolicy.MAX_SAMPLE_GAP_MS && sample.framesDecoded > lastFrames) playedMs += gap
        lastAt = sample.statsUpdatedAtMs
        lastFrames = sample.framesDecoded
        if (playedMs >= REARM_PLAYBACK_MS) available = true
    }
}
