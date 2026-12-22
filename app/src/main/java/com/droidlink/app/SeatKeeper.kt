package com.droidlink.app

import android.util.Log
import com.google.firebase.database.*
import kotlinx.coroutines.*

/**
 * Sits this player back down in the same seat after a dropped signaling connection.
 * The SDK reports the loss while it is still offline, so restoring has to be retried.
 * Start it only after the server has confirmed the claim.
 */
internal class SeatKeeper(
    private val scope: CoroutineScope,
    private val claim: DatabaseReference,
    private val restore: suspend (SeatKeeper) -> Unit
) {
    var closed = false
        private set
    // True from the start: the connection can drop before the first event arrives.
    private var held = true
    private var lostWhileRestoring = false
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
        held = false
        lostWhileRestoring = true
        if (closed || job?.isActive == true) return
        job = scope.launch {
            repeat(ATTEMPTS) {
                // The server may show the seat as still ours, for example after a stale first event.
                if (held) return@launch
                lostWhileRestoring = false
                try {
                    // Offline answers come from a local cache and cannot show whether the room still exists.
                    awaitConnection()
                    restore(this@SeatKeeper)
                    if (closed) return@launch
                    Log.w("DroidLink", "CLAIM_RESTORED: attempt=${it + 1}")
                    start()
                    // Another drop during the attempt leaves the seat empty again. Go round once more.
                    if (!lostWhileRestoring) return@launch
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Log.w("DroidLink", "CLAIM_RESTORE_RETRY: attempt=${it + 1} reason=${e.message}")
                    delay(RETRY_MS)
                }
            }
            Log.w("DroidLink", "CLAIM_NOT_RESTORED")
        }
    }

    private suspend fun awaitConnection() {
        val connected = CompletableDeferred<Unit>()
        val ref = claim.database.getReference(".info/connected")
        val watch = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { if (snapshot.value == true) connected.complete(Unit) }
            override fun onCancelled(error: DatabaseError) { connected.completeExceptionally(error.toException()) }
        }
        ref.addValueEventListener(watch)
        try { connected.await() } finally { ref.removeEventListener(watch) }
    }

    private companion object {
        // Covers the reconnect grace and a host that needs a moment to come back.
        const val ATTEMPTS = 40
        const val RETRY_MS = 2_000L
    }
}
