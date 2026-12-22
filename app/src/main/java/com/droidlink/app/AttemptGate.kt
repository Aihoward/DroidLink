package com.droidlink.app

import java.util.concurrent.atomic.AtomicLong

/** Lets a late asynchronous result discover that a newer attempt, or a close, has replaced it. */
class AttemptGate {
    private val current = AtomicLong()
    fun begin(): Long = current.incrementAndGet()
    fun invalidate() { current.incrementAndGet() }
    fun isCurrent(attempt: Long) = current.get() == attempt
}
