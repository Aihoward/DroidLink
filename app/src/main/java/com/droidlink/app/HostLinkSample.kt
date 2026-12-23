package com.droidlink.app

import org.webrtc.*

/** The few numbers the guard needs, read once a second from the sending side. */
data class HostLinkSample(val rttMs: Double?, val bytesSent: Long) {
    companion object {
        fun from(report: RTCStatsReport): HostLinkSample {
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
