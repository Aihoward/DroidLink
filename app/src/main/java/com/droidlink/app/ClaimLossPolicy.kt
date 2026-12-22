package com.droidlink.app

/**
 * Firebase removes a player's seat claim whenever that player's signaling socket drops, even for a
 * moment and even if the direct video connection is fine or already recovering. A lost claim is
 * therefore not proof that the player left.
 */
object ClaimLossPolicy {
    /**
     * An established peer has its own disconnect grace. Anything earlier has nothing to preserve.
     * A deliberate exit closes the control channel, usually before Firebase reports the lost claim.
     */
    fun keepPeer(peerState: String?, controlsClosed: Boolean) = !controlsClosed && peerState in setOf("CONNECTED", "DISCONNECTED", "FAILED")

    /** The seat belongs to someone else now, so the kept peer must make way. */
    fun replaced(keptJoinerId: String?, claimingJoinerId: String) = keptJoinerId != null && keptJoinerId != claimingJoinerId
}
