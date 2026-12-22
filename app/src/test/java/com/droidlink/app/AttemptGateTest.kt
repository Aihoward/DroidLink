package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class AttemptGateTest {
    @Test fun lateResultFromBeforeAReconnectIsRejected() {
        val gate = AttemptGate()
        val slow = gate.begin()
        gate.invalidate() // session closed for recovery
        val fresh = gate.begin()
        assertFalse(gate.isCurrent(slow))
        assertTrue(gate.isCurrent(fresh))
    }

    @Test fun closeWithoutARestartRejectsThePendingResult() {
        val gate = AttemptGate()
        val pending = gate.begin()
        assertTrue(gate.isCurrent(pending))
        gate.invalidate()
        assertFalse(gate.isCurrent(pending))
    }
}
