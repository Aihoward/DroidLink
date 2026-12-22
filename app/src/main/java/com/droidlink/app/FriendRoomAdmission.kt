package com.droidlink.app

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import kotlinx.coroutines.*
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

    fun create(metadata: MultiplayerParticipantMetadata, done: (String) -> Unit, fail: (String) -> Unit) {
        val host = uid ?: return fail("Connect to Friends before hosting a protected room.")
        scope.launch {
            val code = "0" + random.nextInt(100_000).toString().padStart(5,'0')
            val room = rooms.child(code)
            val instance = UUID.randomUUID().toString()
            var created = false
            try {
                // Create-only rules reject collisions. Never convert a protected failure to a guest room.
                room.child("meta").setValue(mapOf("host" to host,"instance" to instance,
                    "createdAt" to ServerValue.TIMESTAMP,"appVersion" to metadata.appVersion,
                    "protocolVersion" to metadata.protocolVersion)).await()
                created = true
                room.onDisconnect().removeValue().await()
                room.child("live").setValue(ServerValue.TIMESTAMP).await()
                hostLeases[code] = scope.launch {
                    while (isActive) {
                        delay(FriendPolicy.HEARTBEAT_MS)
                        try { room.child("live").setValue(ServerValue.TIMESTAMP).await() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { break }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (created) delete(code)
                fail("Could not create a protected room. Retry or choose room-code hosting.")
                return@launch
            }
            done(code)
        }
    }

    fun delete(code: String) {
        hostLeases.remove(code)?.cancel()
        val room = rooms.child(code)
        room.removeValue().addOnSuccessListener { room.onDisconnect().cancel() }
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
                check(if (recovery) joined && invitation.hasChild("recoverAt") else !joined && expected != null)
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
                    val claim = mapOf("uid" to id,"joinerId" to joinerId,"inviteAt" to at,
                        "claimedAt" to ServerValue.TIMESTAMP,"appVersion" to metadata.appVersion,
                        "protocolVersion" to metadata.protocolVersion,"displayName" to metadata.displayName)
                    val changes = mutableMapOf<String,Any?>(
                        "friendRooms/$code/claims/$slot" to claim,
                        "friendSeats/$id" to mapOf("code" to code,"slot" to slot.toString(),"joinerId" to joinerId))
                    if (!joined) changes["$invitePath/joined"] = true
                    else {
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

    fun release(code: String, assignment: RemoteSlotAssignment, recovery: Boolean = false) {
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
                .addOnFailureListener { release(code,assignment) }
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
