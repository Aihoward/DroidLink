package com.droidlink.app

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID

/** Authorization and slot ownership only. The existing room manager still handles SDP and ICE. */
internal class FriendRoomAdmission(
    private val root: DatabaseReference,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val random = SecureRandom()
    private val rooms = root.child("friendRooms")
    private val uid get() = auth.uid
    private val hostLeases = mutableMapOf<String, Job>()
    private val invitePaths = mutableMapOf<String, String>()
    private val keepers = mutableMapOf<String, SeatKeeper>()

    fun create(metadata: MultiplayerParticipantMetadata, done: (String) -> Unit, fail: (String) -> Unit) {
        val host = uid ?: return fail("Connect to Friends before hosting a protected room.")
        scope.launch {
            var code = ""
            var room = rooms
            val instance = UUID.randomUUID().toString()
            var created = false
            try {
                // Create-only rules reject collisions. Never convert a protected failure to a guest room.
                for (attempt in 1..CREATE_ATTEMPTS) {
                    code = "0" + random.nextInt(100_000).toString().padStart(5,'0')
                    room = rooms.child(code)
                    try {
                        room.child("meta").setValue(mapOf("host" to host,"instance" to instance,
                            "createdAt" to ServerValue.TIMESTAMP,"appVersion" to metadata.appVersion,
                            "protocolVersion" to metadata.protocolVersion)).await()
                        break
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        if (attempt == CREATE_ATTEMPTS) throw e
                        // The rules only allow this for a room abandoned over two hours ago.
                        try { room.removeValue().await() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { }
                    }
                }
                created = true
                beat(room)
                hostLeases[code] = lease(room)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (created) delete(code)
                fail("Could not create a protected room. Retry or choose room-code hosting.")
                return@launch
            }
            done(code)
        }
    }

    /** A lost connection only pauses admission. The room, its players and signaling stay in place. */
    private suspend fun beat(room: DatabaseReference) {
        val live = room.child("live")
        live.onDisconnect().removeValue().await()
        live.setValue(ServerValue.TIMESTAMP).await()
    }

    private fun lease(room: DatabaseReference) = scope.launch {
        val reconnected = Channel<Unit>(Channel.CONFLATED)
        val connection = room.database.getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { if (snapshot.value == true) reconnected.trySend(Unit) }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        connection.addValueEventListener(listener)
        try {
            while (isActive) {
                // Reopen admission as soon as the host is back, not up to a minute later.
                withTimeoutOrNull(FriendPolicy.HEARTBEAT_MS) { reconnected.receive() }
                try { beat(room) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w(TAG, "PRIVATE_ROOM_HEARTBEAT_FAILED", e) }
            }
        } finally { connection.removeEventListener(listener) }
    }

    fun delete(code: String) {
        hostLeases.remove(code)?.cancel()
        val room = rooms.child(code)
        room.removeValue().addOnSuccessListener { room.child("live").onDisconnect().cancel() }
    }

    fun claim(code: String, joinerId: String, metadata: MultiplayerParticipantMetadata, expected: FriendInvite?,
              recovery: Boolean, done: (RemoteSlotAssignment) -> Unit, fail: (String) -> Unit) {
        val id = uid ?: return fail("This room requires a signed-in invitation.")
        val room = rooms.child(code)
        scope.launch {
            var assignment: RemoteSlotAssignment? = null
            try {
                val meta = room.child("meta").get().await()
                val host = meta.child("host").value as String
                val instance = meta.child("instance").value as String
                val version = meta.child("appVersion").value as? String
                val protocol = (meta.child("protocolVersion").value as? Number)?.toInt()
                if (MultiplayerCompatibility.evaluate(metadata.appVersion,metadata.protocolVersion,version,protocol)
                    != CompatibilityResult.COMPATIBLE) {
                    fail("Version Mismatch")
                    return@launch
                }
                val invitePath = "friendInvites/$id/$host"
                val invitation = root.child(invitePath).get().await()
                val at = (invitation.child("createdAt").value as Number).toLong()
                val joined = invitation.child("joined").value == true
                check(invitation.child("instance").value == instance && invitation.child("roomCode").value == code)
                check(expected == null || (expected.sender == host && expected.createdAt == at && expected.instance == instance))
                val released = invitation.hasChild("recoverAt")
                val seated = joined && root.child("friendSeats/$id/code").get().await().value == code
                check(if (recovery) joined && (released || seated) else !joined && expected != null)
                for (attempt in RemotePlayerSlots.activeRemoteSlots.indices) {
                    val claims = room.child("claims").get().await()
                    val taken = claims.children.mapNotNull { child ->
                        child.key?.toIntOrNull()?.let { it to (child.child("joinerId").value as? String) }
                    }.toMap()
                    val slot = RemotePlayerSlots.authoritativeSlotFor(joinerId,taken)
                    if (slot == null) {
                        fail("Session is full (Host + Player 2 + Player 3 + Player 4)")
                        return@launch
                    }
                    val claim = claimFor(id,joinerId,at,metadata)
                    val changes = mutableMapOf<String,Any?>(
                        "friendRooms/$code/claims/$slot" to claim,
                        "friendSeats/$id" to mapOf("code" to code,"slot" to slot.toString(),"joinerId" to joinerId))
                    if (!joined) changes["$invitePath/joined"] = true
                    else if (released) {
                        changes["$invitePath/recoverAt"] = null
                        changes["$invitePath/recoverToken"] = null
                    }
                    try {
                        root.updateChildren(changes).await()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        // Retry only if a competing claim took this slot.
                        if (!room.child("claims/$slot").get().await().exists()) throw e
                        continue
                    }
                    assignment = RemoteSlotAssignment(slot,joinerId)
                    invitePaths[joinerId] = invitePath
                    room.child("claims/$slot").onDisconnect().removeValue().await()
                    break
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                assignment?.let { release(code,it) }
                fail("Protected room unavailable. Check your invitation or ask the host to resend.")
                return@launch
            }
            assignment?.let(done) ?: fail("Session is full")
        }
    }

    private fun claimFor(id: String, joinerId: String, inviteAt: Long, metadata: MultiplayerParticipantMetadata) =
        mapOf("uid" to id,"joinerId" to joinerId,"inviteAt" to inviteAt,
            "claimedAt" to ServerValue.TIMESTAMP,"appVersion" to metadata.appVersion,
            "protocolVersion" to metadata.protocolVersion,"displayName" to metadata.displayName)

    /** Sits this player back down in the same seat after the server drops the claim. */
    fun keep(code: String, assignment: RemoteSlotAssignment, metadata: MultiplayerParticipantMetadata) {
        val id = uid ?: return
        val path = invitePaths[assignment.joinerId] ?: return
        val claim = rooms.child(code).child("claims/${assignment.playerSlot}")
        SeatKeeper(claim) { keeper ->
            val at = (root.child(path).get().await().child("createdAt").value as Number).toLong()
            claim.setValue(claimFor(id,assignment.joinerId,at,metadata)).await()
            // The player may have left while this was in flight.
            if (keepers[assignment.joinerId] !== keeper) removeOwned(claim,assignment.joinerId) {}
            else claim.onDisconnect().removeValue().await()
        }.also { keepers[assignment.joinerId] = it }.start()
    }

    private inner class SeatKeeper(private val claim: DatabaseReference, private val restore: suspend (SeatKeeper) -> Unit) {
        private var held = false
        private var closed = false
        private var attached = false
        private var job: Job? = null
        private val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { if (snapshot.exists()) held = true else lost() }
            // While the host is also offline the rules hide the empty seat. Treat that as lost.
            override fun onCancelled(error: DatabaseError) { attached = false; lost() }
        }

        fun start() { if (!attached && !closed) { attached = true; claim.addValueEventListener(listener) } }

        fun stop() { closed = true; job?.cancel(); claim.removeEventListener(listener) }

        private fun lost() {
            if (!held || closed || job?.isActive == true) return
            job = scope.launch {
                repeat(RESTORE_ATTEMPTS) {
                    try {
                        restore(this@SeatKeeper)
                        Log.w(TAG, "PRIVATE_SEAT_RESTORED")
                        start()
                        return@launch
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { delay(RESTORE_RETRY_MS) }
                }
                Log.w(TAG, "PRIVATE_SEAT_NOT_RESTORED")
            }
        }
    }

    private companion object {
        const val TAG = "DroidLink"
        const val CREATE_ATTEMPTS = 5
        // Longer than the time a host needs to come back and reopen the room.
        const val RESTORE_ATTEMPTS = 20
        const val RESTORE_RETRY_MS = 4_000L
    }

    fun release(code: String, assignment: RemoteSlotAssignment, recovery: Boolean = false) {
        keepers.remove(assignment.joinerId)?.stop()
        val ref = rooms.child(code).child("claims/${assignment.playerSlot}")
        val id = uid ?: return
        val path = invitePaths.remove(assignment.joinerId)
        if (recovery && path != null) {
            // Recovery is granted only while giving up the matching live seat.
            root.updateChildren(mapOf(
                "friendRooms/$code/claims/${assignment.playerSlot}" to null,
                "friendSeats/$id" to null,
                "$path/recoverAt" to ServerValue.TIMESTAMP,
                "$path/recoverToken" to assignment.joinerId
            )).addOnSuccessListener { ref.onDisconnect().cancel() }
                // The connection already dropped the claim. Keep the seat pointer as proof for the rejoin.
                .addOnFailureListener { removeOwned(ref,assignment.joinerId) { ref.onDisconnect().cancel() } }
            return
        }
        // Check joinerId on both records to protect a replacement seat from late cleanup.
        removeOwned(ref,assignment.joinerId) {
            ref.onDisconnect().cancel()
            removeOwned(root.child("friendSeats/$id"),assignment.joinerId) {}
        }
    }

    private fun removeOwned(ref: DatabaseReference, token: String, done: () -> Unit) {
        ref.runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                if (currentData.value != null && currentData.child("joinerId").value != token) return Transaction.abort()
                currentData.value = null
                return Transaction.success(currentData)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (committed && error == null) done()
            }
        },false)
    }
}
