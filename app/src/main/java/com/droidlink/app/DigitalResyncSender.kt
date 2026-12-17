package com.droidlink.app

/**
 * Builds the joiner's resync burst on the ordered control channel: RESET, then KEY DOWN for each
 * button still physically held, then the D-pad if it is not neutral. Uses existing v3 layouts only.
 */
class DigitalResyncSender(
    private val state: DigitalResyncState,
    private val send: (String) -> Boolean,
    private val nextSequence: () -> Long,
    private val nowMs: () -> Long
) {
    data class Header(val session: String, val device: String, val slot: Int, val rttMs: Long)

    /** Returns true only if every message was accepted; otherwise the resync stays pending. */
    fun resync(header: Header, dpad: DpadState, reason: String): Boolean {
        val sentAt = nowMs()
        val base = "${header.session}|${header.device}|${header.slot}"
        var ok = send("RESET|$base|${nextSequence()}|$sentAt|resync $reason")
        for (key in state.heldKeys()) {
            if (!ok) break
            ok = send("KEY|$base|${nextSequence()}|$sentAt|0|${header.rttMs}|$key|DOWN")
        }
        if (ok && dpad != DpadState()) ok = send("DPAD|$base|${nextSequence()}|$sentAt|0|${header.rttMs}|${dpad.x}|${dpad.y}|RESYNC")
        if (ok) state.resynced() else state.sendFailed()
        return ok
    }
}
