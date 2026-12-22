package com.droidlink.app

import android.util.Log
import com.google.firebase.database.*
import kotlinx.coroutines.*

/**
 * Sits this player back down in the same seat after a dropped signaling connection.
 * The SDK reports the loss while it is still offline, so restoring has to be retried.
 */
internal class SeatKeeper(
    private val scope: CoroutineScope,
    private val claim: DatabaseReference,
    private val restore: suspend (SeatKeeper) -> Unit
) {
    var closed = false
        private set
    private var held = false
    private var attached = false
    private var job: Job? = null
    private val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) { if (snapshot.exists()) held = true else lost() }
        // While a private host is also offline, the rules hide the empty seat. Treat that as lost.
        override fun onCancelled(error: DatabaseError) { attached = false; lost() }
    }

    fun start() {
        if (attached || closed) return
        attached = true
        claim.addValueEventListener(listener)
    }

    /** Call before the player gives up the seat on purpose. */
    fun stop() {
        closed = true
        job?.cancel()
        claim.removeEventListener(listener)
    }

    private fun lost() {
        if (!held || closed || job?.isActive == true) return
        job = scope.launch {
            repeat(ATTEMPTS) {
                try {
                    restore(this@SeatKeeper)
                    Log.w("DroidLink", "CLAIM_RESTORED: attempt=${it + 1}")
                    start()
                    return@launch
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { delay(RETRY_MS) }
            }
            Log.w("DroidLink", "CLAIM_NOT_RESTORED")
        }
    }

    private companion object {
        // Covers the reconnect grace and a host that needs a moment to come back.
        const val ATTEMPTS = 40
        const val RETRY_MS = 2_000L
    }
}
