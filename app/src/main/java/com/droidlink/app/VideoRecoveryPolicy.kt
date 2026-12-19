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
