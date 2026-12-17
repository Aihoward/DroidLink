package com.droidlink.app

/** Main-thread confined trailing update: one pending state, never an accumulating queue. */
class LatestAnalogUpdate(
    private val intervalMs: Long,
    private val nowMs: () -> Long,
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val send: (FloatArray, Long) -> Unit
) {
    private var lastSentMs: Long? = null
    private var pending: FloatArray? = null
    private var pendingEventTime = 0L
    private var scheduled = false
    private var lastSentValues: FloatArray? = null

    /** Optional: when true for (lastSent, pending, next), the pending state is sent before [next] replaces it. */
    var deliverBeforeReplace: ((FloatArray?, FloatArray, FloatArray) -> Boolean)? = null

    private val flush = Runnable {
        scheduled = false
        pending?.let { values ->
            pending = null
            lastSentMs = nowMs()
            lastSentValues = values
            send(values, pendingEventTime)
        }
    }

    init { require(intervalMs > 0) }

    fun offer(values: FloatArray, eventTimeMs: Long) {
        val held = pending
        if (held != null && deliverBeforeReplace?.invoke(lastSentValues, held, values) == true) {
            if (scheduled) cancel(flush)
            flush.run()
        }
        pending = values
        pendingEventTime = eventTimeMs
        val now = nowMs()
        val remaining = lastSentMs?.let { (intervalMs - (now - it)).coerceAtLeast(0L) } ?: 0L
        if (remaining == 0L) {
            if (scheduled) cancel(flush)
            flush.run()
        } else if (!scheduled) {
            scheduled = true
            schedule(flush, remaining)
        }
    }

    fun reset() {
        if (scheduled) cancel(flush)
        scheduled = false
        pending = null
        lastSentMs = null
        lastSentValues = null
    }
}
