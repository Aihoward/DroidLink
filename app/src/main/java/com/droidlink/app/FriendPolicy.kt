package com.droidlink.app

object FriendPolicy {
    private val idPattern = Regex("^[A-Za-z0-9_-]{20,128}$")
    const val PRESENCE_TTL_MS = 90_000L
    const val INVITE_TTL_MS = 120_000L
    fun validId(id: String) = idPattern.matches(id)
    fun requestKey(sender: String, recipient: String) = "${sender}_${recipient}"
    fun canRequest(self: String, other: String) = validId(self) && validId(other) && self != other
    fun fresh(timestamp: Long, now: Long, ttl: Long) = timestamp > 0L && now >= timestamp && now - timestamp <= ttl
}

data class FriendRelationship(val sender: String, val recipient: String, val status: String) {
    val key get() = FriendPolicy.requestKey(sender, recipient)
    fun other(self: String) = if (self == sender) recipient else sender
}
data class FriendEntry(val relationship: FriendRelationship, val displayName: String, val online: Boolean)
data class FriendInvite(val sender: String, val roomCode: String, val createdAt: Long, val displayName: String = "Player")
data class FriendState(
    val id: String = "",
    val loading: Boolean = false,
    val status: String = "",
    val entries: List<FriendEntry> = emptyList(),
    val invites: List<FriendInvite> = emptyList(),
    val blocked: Set<String> = emptySet()
)
