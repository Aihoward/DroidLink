package com.droidlink.app

import org.webrtc.CapturerObserver
import org.webrtc.VideoFrame

/** Forwards synchronously without retaining/copying frames; optional diagnostics run afterwards. */
class ForwardFirstCapturerObserver(
    private val delegate: CapturerObserver,
    private val diagnostics: (VideoFrame) -> Unit,
    private val diagnosticFailure: (Exception) -> Unit
) : CapturerObserver {
    private var frames = 0L
    val forwardDurations = LatencyWindow(512)

    override fun onCapturerStarted(success: Boolean) = delegate.onCapturerStarted(success)
    override fun onCapturerStopped() = delegate.onCapturerStopped()

    override fun onFrameCaptured(frame: VideoFrame) {
        // Sample one in 30 forwards. These are local callback durations, not encode latency.
        val sample = frames++ % 30L == 0L
        val started = if (sample) System.nanoTime() else 0L
        delegate.onFrameCaptured(frame)
        if (sample) forwardDurations.recordMicros((System.nanoTime() - started) / 1000)
        try { diagnostics(frame) } catch (error: Exception) { diagnosticFailure(error) }
    }
}
