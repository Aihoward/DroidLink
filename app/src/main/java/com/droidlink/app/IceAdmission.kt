package com.droidlink.app

/**
 * Drops repeated ICE candidates and floods. The limit applies to a sliding window, because a long
 * session that changes networks legitimately collects more candidates than one connection needs.
 */
class IceAdmission {
    companion object { const val WINDOW_MS = 10 * 60 * 1_000L }
    private val accepted = LinkedHashMap<String, Long>()

    fun accept(key: String, nowMs: Long): Boolean {
        val oldest = accepted.entries.iterator()
        while (oldest.hasNext() && nowMs - oldest.next().value > WINDOW_MS) oldest.remove()
        if (key in accepted || accepted.size >= SessionSecurityPolicy.MAX_PENDING_ICE) return false
        accepted[key] = nowMs
        return true
    }
}
