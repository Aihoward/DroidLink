package com.droidlink.app

object SessionSecurityPolicy {
    const val MAX_SDP_BYTES = 256 * 1024
    const val MAX_ICE_BYTES = 4 * 1024
    const val MAX_CONTROL_BYTES = 2 * 1024
    const val MAX_PENDING_ICE = 256
    const val MAX_SIGNAL_AGE_MS = 2 * 60 * 60 * 1_000L
    private val roomCodePattern = Regex("^[0-9]{6}$")
    private val sidePattern = Regex("^(host|client)$")
    private val appVersionPattern = Regex("^[A-Za-z0-9._+-]{1,32}$")

    fun validRoomCode(code: String) = roomCodePattern.matches(code)
    fun validSide(side: String) = sidePattern.matches(side)
    fun validRemoteSlot(slot: Int) = RemotePlayerSlots.isActiveRemote(slot)
    fun validAppVersion(version: String) = appVersionPattern.matches(version)
    fun validProtocolVersion(version: Int) = version in 1..1_000
    fun validDisplayName(name: String) =
        name.isNotBlank() && name.length <= ProfilePolicy.MAX_DISPLAY_NAME_LENGTH && name.none(Char::isISOControl)

    fun validParticipantMetadata(metadata: MultiplayerParticipantMetadata) =
        validAppVersion(metadata.appVersion) &&
            validProtocolVersion(metadata.protocolVersion) &&
            validDisplayName(metadata.displayName)

    fun validSdp(sdp: String): Boolean {
        val size = sdp.toByteArray(Charsets.UTF_8).size
        return size in 16..MAX_SDP_BYTES &&
            sdp.startsWith("v=0") &&
            sdp.contains("a=fingerprint:") &&
            sdp.contains("m=video") &&
            !sdp.contains('\u0000')
    }

    fun validIce(candidate: String, mid: String?, line: Int): Boolean {
        val size = candidate.toByteArray(Charsets.UTF_8).size
        return size in 12..MAX_ICE_BYTES &&
            candidate.startsWith("candidate:") &&
            !candidate.contains('\u0000') &&
            line in 0..16 &&
            (mid == null || mid.length <= 64)
    }

    fun validControlPayloadSize(bytes: Int) = bytes in 1..MAX_CONTROL_BYTES
    // For times already corrected with the server offset (invites and presence).
    const val CLOCK_MARGIN_MS = 750L
    // Room and ICE timestamps come from the server but are compared with this device's own clock,
    // which can run minutes behind. A strict check then reports "Room expired" for a new room
    // and discards every network candidate. This never lengthens the maximum age.
    const val DEVICE_CLOCK_SKEW_MS = 5 * 60 * 1_000L
    fun fresh(createdAtMs: Long, nowMs: Long = System.currentTimeMillis()) =
        createdAtMs > 0L && createdAtMs <= nowMs + DEVICE_CLOCK_SKEW_MS && nowMs - createdAtMs <= MAX_SIGNAL_AGE_MS
}
