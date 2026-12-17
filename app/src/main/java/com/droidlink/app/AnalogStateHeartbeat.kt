package com.droidlink.app

/** Main-thread confined retry of known state, not controller polling or input prediction. */
class AnalogStateHeartbeat(
    private val intervalMs: Long,
    private val nowMs: () -> Long,
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val send: (FloatArray, Long) -> Unit
) {
    private var latest: FloatArray? = null
    private var scheduled = false
    private val tick: Runnable = Runnable {
        scheduled = false
        latest?.let { send(it, nowMs()) }
        if (latest != null && !scheduled) arm()
    }
    init { require(intervalMs > 0) }
    fun update(values: FloatArray) { latest = values; if (!scheduled) arm() }
    fun ensureStarted(initial: FloatArray) { if (latest == null) update(initial) }
    fun transmitted() { if (latest != null) { if (scheduled) cancel(tick); arm() } }
    fun stop() { latest = null; if (scheduled) cancel(tick); scheduled = false }
    private fun arm() { scheduled = true; schedule(tick, intervalMs) }
}
