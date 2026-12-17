package com.droidlink.app

/**
 * Joiner-side record of the digital state the host should currently see.
 * A lost KEY/DPAD send or a reopened control channel marks it pending; the caller then
 * sends RESET and replays held buttons so a dropped release cannot leave a button stuck.
 * Main-thread confined.
 */
class DigitalResyncState {
    private val held = linkedSetOf<Int>()
    private var opened = false
    private var open = false
    var pending = false
        private set

    fun key(keyCode: Int, down: Boolean) { if (down) held.add(keyCode) else held.remove(keyCode) }
    fun heldKeys(): List<Int> = held.toList()
    fun sendFailed() { pending = true }

    /** Messages buffered on a closing channel can be lost, so any close after the first open needs a resync. */
    fun channelClosed() { open = false; if (opened) pending = true }

    /** Returns true when a full resync must be sent now. The first open of a session needs none; a duplicate OPEN is ignored. */
    fun channelOpened(): Boolean {
        if (open) return false
        open = true
        val resync = opened || pending
        opened = true
        return resync
    }

    fun resynced() { pending = false }
    fun clearHeld() { held.clear() }
    fun clear() { held.clear(); pending = false; opened = false; open = false }
}
