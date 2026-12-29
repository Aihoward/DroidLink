package com.droidlink.app

data class MultiplayerParticipantMetadata(
    val appVersion: String,
    val protocolVersion: Int,
    val displayName: String
)

enum class CompatibilityResult {
    COMPATIBLE,
    MISSING_METADATA,
    APP_VERSION_MISMATCH,
    PROTOCOL_VERSION_MISMATCH
}

object MultiplayerCompatibility {
    const val PROTOCOL_VERSION = 1

    /**
     * The version players must share, sent to the room instead of the app's own version. 4.1 only plays with "4.1", and
     * voice chat does not change how the game is streamed or controlled, so 4.2 keeps this value and both can play together.
     * Raise it only for a change that really breaks play between versions.
     */
    const val PLAY_VERSION = "4.1"

    fun evaluate(
        localAppVersion: String,
        localProtocolVersion: Int,
        remoteAppVersion: String?,
        remoteProtocolVersion: Int?
    ): CompatibilityResult = when {
        remoteAppVersion.isNullOrBlank() || remoteProtocolVersion == null -> CompatibilityResult.MISSING_METADATA
        localAppVersion != remoteAppVersion -> CompatibilityResult.APP_VERSION_MISMATCH
        localProtocolVersion != remoteProtocolVersion -> CompatibilityResult.PROTOCOL_VERSION_MISMATCH
        else -> CompatibilityResult.COMPATIBLE
    }
}
