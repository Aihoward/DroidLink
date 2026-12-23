package com.droidlink.app

/**
 * Keeps a weak host connection from building a queue. A router or Wi-Fi radio that is asked for more than
 * it can carry holds packets back, so everything arrives late, including what the player sees after a press.
 * The first sign is a round trip that rises above this connection's own best, whatever the distance.
 *
 * It only sets a bitrate ceiling. Frame rate and resolution stay with VideoQualityPolicy. If sending less
 * does not shorten the round trip, the delay is not ours to fix, so full quality comes back.
 */
class HostLinkGuard(private val floorBps: Int = FLOOR_BPS) {
    companion object {
        const val SAMPLE_MS = 500L
        const val FLOOR_BPS = 1_500_000
        const val BASELINE_WINDOW_MS = 120_000L
        const val RISE_MS = 30.0
        const val SEVERE_MS = 100.0
        const val CALM_MS = 15.0
        const val CUT_GAP_MS = 1_500L
        const val RAISE_GAP_MS = 2_000L
        const val CALM_FOR_MS = 5_000L
        const val JUDGE_AFTER_MS = 8_000L
        const val STAND_DOWN_MS = 60_000L
    }

    private val history = ArrayDeque<Pair<Long, Double>>()
    private var risen = 0
    private var calmSince: Long? = null
    private var changedAt = Long.MIN_VALUE / 2
    private var firstCutAt: Long? = null
    private var queueAtFirstCut = 0.0
    private var standDownUntil = Long.MIN_VALUE / 2
    /** Null means no extra ceiling. */
    var capBps: Int? = null
        private set
    var queueMs = 0.0
        private set

    fun reset() {
        history.clear(); risen = 0; calmSince = null; capBps = null; queueMs = 0.0
        changedAt = Long.MIN_VALUE / 2; firstCutAt = null; queueAtFirstCut = 0.0; standDownUntil = Long.MIN_VALUE / 2
    }

    /** Returns true when [capBps] changed. */
    fun observe(nowMs: Long, rttMs: Double?, sentBps: Long?, ceilingBps: Int): Boolean {
        if (rttMs == null || rttMs <= 0.0 || !rttMs.isFinite()) return false
        history.addLast(nowMs to rttMs)
        while (nowMs - history.first().first > BASELINE_WINDOW_MS) history.removeFirst()
        val best = history.minOf { it.second }
        queueMs = rttMs - best
        // Long routes vary more, so a rise has to be meaningful for this route too.
        val high = queueMs >= maxOf(RISE_MS, best * .4)
        val severe = queueMs >= maxOf(SEVERE_MS, best)
        val calm = queueMs <= maxOf(CALM_MS, best * .2)
        risen = if (high) risen + 1 else 0
        calmSince = if (calm) calmSince ?: nowMs else null
        val current = capBps
        if (calm) firstCutAt = null

        val cutAt = firstCutAt
        if (current != null && cutAt != null && nowMs - cutAt >= JUDGE_AFTER_MS && queueMs >= queueAtFirstCut * .7) {
            standDownUntil = nowMs + STAND_DOWN_MS
            firstCutAt = null; capBps = null; changedAt = nowMs
            return true
        }
        if (nowMs >= standDownUntil && (severe || risen >= 3) && nowMs - changedAt >= CUT_GAP_MS) {
            val sent = sentBps?.takeIf { it > 0 }?.coerceAtMost(ceilingBps.toLong())?.toInt() ?: ceilingBps
            val carried = minOf(current ?: ceilingBps, sent)
            val next = (carried * (if (severe) .5 else .75)).toInt().coerceAtLeast(minOf(floorBps, ceilingBps))
            if (next >= (current ?: ceilingBps)) return false
            if (firstCutAt == null) { firstCutAt = nowMs; queueAtFirstCut = queueMs }
            capBps = next; changedAt = nowMs
            return true
        }
        val restedMs = calmSince?.let { nowMs - it } ?: 0L
        if (current != null && restedMs >= CALM_FOR_MS && nowMs - changedAt >= RAISE_GAP_MS) {
            val next = current * 23L / 20L
            capBps = if (next >= ceilingBps) null else next.toInt()
            changedAt = nowMs
            return true
        }
        return false
    }
}
