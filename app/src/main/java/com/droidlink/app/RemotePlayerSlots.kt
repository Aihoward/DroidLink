package com.droidlink.app

object RemotePlayerSlots {
    const val HOST = 1
    const val PLAYER_2 = 2
    const val PLAYER_3 = 3
    const val PLAYER_4 = 4
    const val MAX_TOTAL_PLAYERS = 4
    const val MAX_REMOTE_PLAYERS = 3

    val activeRemoteSlots = listOf(PLAYER_2, PLAYER_3, PLAYER_4)
    // Keep the proven P2/P3 device set until a third joiner actually claims P4.
    val controllerSlotsAtHostStart = listOf(PLAYER_2, PLAYER_3)

    fun isActiveRemote(slot: Int) = slot in activeRemoteSlots

    fun controllerDeviceName(slot: Int): String {
        require(isActiveRemote(slot)) { "Unsupported remote player slot: $slot" }
        return "DroidLink Player $slot"
    }

    fun packetMatches(authoritativeSlot: Int, declaredSlot: Int?) =
        isActiveRemote(authoritativeSlot) && declaredSlot == authoritativeSlot

    fun authoritativeSlotFor(participantId: String, claimedBySlot: Map<Int, String?>): Int? {
        if (participantId.isBlank()) return null
        val activeClaims = claimedBySlot.filterKeys(::isActiveRemote)
        return activeRemoteSlots.firstOrNull { activeClaims[it] == participantId }
            ?: firstAvailable(activeClaims.keys)
    }

    /**
     * [inUse] seats have no claim, but a player still appears to be connected there. Prefer any other seat.
     * A player who comes back from a lost connection names [previous] and gets that same seat again.
     */
    fun seatFor(participantId: String, claimedBySlot: Map<Int, String?>, inUse: Set<Int>, previous: RemoteSlotAssignment? = null): Int? {
        if (participantId.isBlank()) return null
        if (previous != null && isActiveRemote(previous.playerSlot) &&
            (previous.playerSlot !in claimedBySlot || claimedBySlot[previous.playerSlot] == previous.joinerId)) return previous.playerSlot
        val busy = inUse.filter { it !in claimedBySlot }.associateWith { null }
        return authoritativeSlotFor(participantId, claimedBySlot + busy) ?: authoritativeSlotFor(participantId, claimedBySlot)
    }

    /** Title of the host's ready screen. Every connected player is named, not only the lowest number. */
    fun readyTitle(connected: Set<Int>): String = when (connected.size) {
        0 -> "WAITING FOR PLAYERS"
        1 -> "PLAYER ${connected.single()} READY"
        else -> "PLAYERS ${connected.sorted().joinToString(", ")} READY"
    }

    fun firstAvailable(claimedSlots: Set<Int>): Int? =
        activeRemoteSlots.firstOrNull { it !in claimedSlots }
}
