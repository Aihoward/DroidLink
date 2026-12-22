package com.droidlink.app

object ConnectionIndicatorPolicy {
    fun quality(d: BetaDiagnostics, nowMs: Long): String {
        // Exact states: DISCONNECTED must never match CONNECTED.
        if (d.connectionState in setOf("DISCONNECTED", "FAILED", "CLOSED", "IDLE")) return "OFFLINE"
        if (d.connectionState != "CONNECTED") return "CONNECTING"
        if (d.statsUpdatedAtMs <= 0) return if (d.connectionStateChangedAtMs > 0 && nowMs - d.connectionStateChangedAtMs > 15_000L) "STATS UNAVAILABLE" else "MEASURING"
        if (nowMs - d.statsUpdatedAtMs > 15_000L || nowMs < d.statsUpdatedAtMs) return "STATS UNAVAILABLE"
        val rtt = d.rttMs?.takeIf { it.isFinite() && it >= 0 } ?: return "CONNECTED"
        val jitter = d.jitterMs?.takeIf { it.isFinite() && it >= 0 } ?: return "CONNECTED"
        val loss = d.recentPacketLossPercent?.takeIf { it.isFinite() && it in 0.0..100.0 } ?: return "CONNECTED"
        return when {
            rtt >= 220 || jitter >= 55 || loss >= 8 -> "POOR"
            rtt >= 140 || jitter >= 35 || loss >= 3 -> "FAIR"
            rtt >= 75 || jitter >= 20 || loss >= 1 -> "GOOD"
            else -> "EXCELLENT"
        }
    }

    fun video(d: BetaDiagnostics, receiving: Boolean, nowMs: Long): String {
        // Share the quality label's deadlines so this line cannot say "measuring" forever.
        when (quality(d, nowMs)) {
            "OFFLINE" -> return "No video connection"
            "CONNECTING" -> return "Waiting for connection"
            "MEASURING" -> return "Video measuring…"
            "STATS UNAVAILABLE" -> return "Video stats unavailable"
        }
        val resolution = if (receiving) d.decodedResolution else d.encodedResolution
        // Frames can keep arriving while the decoder is stuck. Show what the player can see.
        val fps = if (receiving) d.decodeFps ?: d.receiveFps else d.encodeFps
        val size = resolution.takeUnless { it in setOf("Unavailable", "Unknown", "—") } ?: "—"
        val rate = fps?.takeIf { it.isFinite() && it >= 0 }?.let { "${it.toInt()} FPS" } ?: "— FPS"
        return "$size · $rate"
    }
}
