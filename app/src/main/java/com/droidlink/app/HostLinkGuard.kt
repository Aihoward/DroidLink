package com.droidlink.app

/**
 * Keeps a weak host connection from building a queue. A router or Wi-Fi radio that is asked for more than
 * it can carry holds packets back, so everything arrives late, including the replies to button presses.
 * The first sign is a round trip that rises above this connection's own best, whatever the distance.
 *
 * Returns only a bitrate ceiling. Frame rate and resolution stay with VideoQualityPolicy.
 */
class HostLinkGuard(private val floorBps: Int = FLOOR_BPS) {
    companion object {
        const val SAMPLE_MS = 1_000L
        const val FLOOR_BPS = 1_200_000
        const val BASELINE_WINDOW_MS = 120_000L
        const val RISE_MS = 30.0
        const val CALM_MS = 15.0
        const val CUT_GAP_MS = 2_000L
        const val CALM_SAMPLES = 5
    }

    private val history = ArrayDeque<Pair<Long, Double>>()
    private var risen = 0
    private var calm = 0
    private var changedAt = Long.MIN_VALUE / 2
    /** Null means no extra ceiling. */
    var capBps: Int? = null
        private set
    var queueMs = 0.0
        private set

    fun reset() { history.clear(); risen = 0; calm = 0; capBps = null; queueMs = 0.0; changedAt = Long.MIN_VALUE / 2 }

    /** Returns true when [capBps] changed. */
    fun observe(nowMs: Long, rttMs: Double?, sentBps: Long?, ceilingBps: Int): Boolean {
        if (rttMs == null || rttMs <= 0.0 || !rttMs.isFinite()) return false
        history.addLast(nowMs to rttMs)
        while (nowMs - history.first().first > BASELINE_WINDOW_MS) history.removeFirst()
        val best = history.minOf { it.second }
        queueMs = rttMs - best
        // Long routes vary more, so a rise has to be meaningful for this route too.
        val high = queueMs >= maxOf(RISE_MS, best * .4)
        risen = if (high) risen + 1 else 0
        calm = if (queueMs <= maxOf(CALM_MS, best * .2)) calm + 1 else 0
        val current = capBps
        if (risen >= 2 && nowMs - changedAt >= CUT_GAP_MS) {
            val carried = minOf(current ?: ceilingBps, sentBps?.takeIf { it > 0 }?.coerceAtMost(ceilingBps.toLong())?.toInt() ?: ceilingBps)
            val next = (carried * 3L / 4L).toInt().coerceAtLeast(minOf(floorBps, ceilingBps))
            if (next >= (current ?: ceilingBps)) return false
            capBps = next; changedAt = nowMs
            return true
        }
        if (current != null && calm >= CALM_SAMPLES && nowMs - changedAt >= CUT_GAP_MS) {
            val next = current * 23L / 20L
            capBps = if (next >= ceilingBps) null else next.toInt()
            changedAt = nowMs
            return true
        }
        return false
    }
}

/** The few numbers the guard needs, read once a second from the sending side. */
data class HostLinkSample(val rttMs: Double?, val bytesSent: Long) {
    companion object {
        fun from(report: org.webrtc.RTCStatsReport): HostLinkSample {
            var rtt: Double? = null
            var bytes = 0L
            report.statsMap.values.forEach { stat ->
                if ((stat.members["kind"] ?: stat.members["mediaType"]) != "video") return@forEach
                when (stat.type) {
                    "remote-inbound-rtp" -> rtt = (stat.members["roundTripTime"] as? Number)?.toDouble()?.times(1_000.0) ?: rtt
                    "outbound-rtp" -> bytes += (stat.members["bytesSent"] as? Number)?.toLong() ?: 0L
                }
            }
            return HostLinkSample(rtt, bytes)
        }
    }
}
