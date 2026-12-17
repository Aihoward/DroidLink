package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class DigitalResyncStateTest {
    @Test fun firstOpenOfSessionNeedsNoResync() {
        val state = DigitalResyncState()
        assertFalse(state.channelOpened())
    }
    @Test fun reopenedChannelResyncsHeldButtonsInPressOrder() {
        val state = DigitalResyncState()
        state.channelOpened()
        state.key(96, true); state.key(97, true); state.key(96, false); state.key(99, true)
        state.channelClosed()
        assertTrue(state.pending)
        assertTrue(state.channelOpened())
        assertEquals(listOf(97, 99), state.heldKeys())
        state.resynced(); assertFalse(state.pending)
    }
    @Test fun failedSendBeforeFirstOpenStillResyncs() {
        val state = DigitalResyncState()
        state.key(96, true); state.sendFailed()
        assertTrue(state.channelOpened())
    }
    @Test fun duplicateOpenNotificationDoesNotResyncTwice() {
        val state = DigitalResyncState()
        assertFalse(state.channelOpened()); assertFalse(state.channelOpened())
        state.channelClosed(); assertTrue(state.channelOpened()); assertFalse(state.channelOpened())
    }
    @Test fun lostReleaseLeavesNothingHeldToReplay() {
        val state = DigitalResyncState()
        state.channelOpened(); state.key(96, true); state.key(96, false); state.sendFailed()
        assertTrue(state.pending); assertTrue(state.heldKeys().isEmpty())
    }
    @Test fun clearForgetsSessionButClearHeldKeepsChannelHistory() {
        val state = DigitalResyncState()
        state.channelOpened(); state.key(96, true); state.clearHeld()
        assertTrue(state.heldKeys().isEmpty()); state.channelClosed(); assertTrue(state.channelOpened())
        state.sendFailed(); state.clear()
        assertFalse(state.pending); assertFalse(state.channelOpened())
    }
}
