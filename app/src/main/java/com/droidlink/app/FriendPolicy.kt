package com.droidlink.app

import java.util.Locale

object FriendPolicy {
    private val idPattern = Regex("^[A-Za-z0-9_-]{20,128}$")
    private val handlePattern = Regex("^[a-z][a-z0-9_]{2,19}$")
    const val PAGE_SIZE = 25
    const val PRESENCE_TTL_MS = 150_000L
    const val HEARTBEAT_MS = 60_000L
    const val INVITE_TTL_MS = 120_000L
    const val DAY_MS = 86_400_000L
    const val MAX_REQUESTS = 20
    fun protectedCode(code: String) = BuildConfig.FRIENDS_ENABLED && code.startsWith("0") && SessionSecurityPolicy.validRoomCode(code)
    fun validId(id: String) = idPattern.matches(id)
    fun requestKey(sender: String, recipient: String) =
        if (sender < recipient) "$sender:$recipient" else "$recipient:$sender"
    fun canRequest(self: String, other: String) = validId(self) && validId(other) && self != other
    fun handle(input: String) = input.trim().removePrefix("@").lowercase(Locale.ROOT).takeIf(handlePattern::matches)
    fun lookup(input: String): String? {
        val term = input.trim()
        return if (term.startsWith("@")) handle(term)?.let { "@$it" } else term.takeIf(::validId)
    }
    // RTDB's serverTimeOffset is an estimate. Don't discard a server-confirmed event
    // when it arrives just ahead of the clock. The rules use authoritative now.
    fun fresh(timestamp: Long, now: Long, ttl: Long) = timestamp > 0L && timestamp <= now + SessionSecurityPolicy.CLOCK_MARGIN_MS && now - timestamp <= ttl

    // Priority across all devices of one user. Stale connections cannot make someone available.
    fun availability(sessions: List<Pair<String,Long>>, now: Long, connected: Boolean): String {
        if (!connected) return "unknown"
        val fresh = sessions.filter { fresh(it.second, now, PRESENCE_TTL_MS) }.map { it.first }
        return listOf("quiet","hosting","playing","busy","online").firstOrNull { it in fresh } ?: "unknown"
    }

    fun sessionStatus(mode: String, active: Boolean, hasRoom: Boolean, starting: Boolean, idle: Boolean): String =
        when {
            mode == "host" && hasRoom -> "hosting"
            mode == "client" && active -> "playing"
            starting || !idle -> "busy"
            else -> "online"
        }
}

data class FriendRelationship(val sender: String, val recipient: String, val status: String, val createdAt: Long = 0L) {
    val key get() = FriendPolicy.requestKey(sender, recipient)
    fun other(self: String) = if (self == sender) recipient else sender
    fun payload(next: String = status) = mapOf("sender" to sender, "recipient" to recipient, "status" to next, "createdAt" to createdAt)
}
data class FriendEntry(val relationship: FriendRelationship, val displayName: String, val availability: String) {
    val online get() = availability != "unknown"
    val available get() = availability == "online"
    val label get() = when (availability) {
        "online" -> "Available"
        "hosting" -> "Hosting"
        "playing" -> "In multiplayer"
        "quiet" -> "Do Not Disturb"
        "busy" -> "Busy"
        else -> "Offline or hidden"
    }
}
data class FriendInvite(val sender: String, val roomCode: String, val createdAt: Long, val instance: String, val displayName: String = "Player")
data class FriendResult(val id: String, val name: String)
data class FriendState(
    val id: String = "",
    val loading: Boolean = false,
    val status: String = "",
    val entries: List<FriendEntry> = emptyList(),
    val sent: Map<String, FriendInvite> = emptyMap(),
    val alert: String = "",
    val alertTab: String = "Friends",
    val invites: List<FriendInvite> = emptyList(),
    val blocked: Set<String> = emptySet(),
    val profileName: String = "",
    val handle: String = "",
    val result: FriendResult? = null,
    val linked: Boolean = false,
    val verified: Boolean = false,
    val connected: Boolean = false,
    val preferences: Map<String,Boolean> = emptyMap(),
    val nextPage: Boolean = false,
    val previousPage: Boolean = false,
    val moreBlocks: Boolean = false,
    val previousBlocks: Boolean = false
) {
    fun enabled(key: String) = preferences[key] ?: (key != "quiet")
}
