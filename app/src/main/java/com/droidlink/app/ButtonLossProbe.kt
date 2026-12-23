package com.droidlink.app

/**
 * Speeds up the resend of a lost button press. Buttons use an ordered, reliable channel. A lost packet there
 * is noticed quickly only if more packets follow it, and with still sticks almost nothing does, so the
 * resend waits for a slow timer. Repeating the current stick state a few times right after a press gives
 * the receiver something to report the gap with. The host already ignores repeated stick states.
 * Main-thread confined.
 */
class ButtonLossProbe(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val sendSticks: () -> Unit
) {
    companion object { val DELAYS_MS = listOf(8L, 16L, 28L, 48L) }
    private val probe = Runnable { sendSticks() }

    fun buttonSent() {
        cancel(probe)
        DELAYS_MS.forEach { schedule(probe, it) }
    }
    fun stop() = cancel(probe)
}
