package com.droidlink.app

import android.util.Log
import com.google.firebase.database.*
import java.security.SecureRandom

data class RemoteSlotAssignment(val playerSlot: Int, val joinerId: String)
data class RemoteParticipantClaim(val playerSlot: Int, val joinerId: String, val displayName: String)

class FirebaseRoomManager {
    companion object {
        private const val TAG = "DroidLink"
    }

    private data class ValueRegistration(val owner: String, val query: Query, val listener: ValueEventListener)
    private data class ChildRegistration(val owner: String, val query: Query, val listener: ChildEventListener)

    // Guest play stays separate from Friends. The isolated project accepts only
    // authenticated requests, so guest rooms get a silent anonymous session.
    private fun prepareGuest(onError: (String) -> Unit, ready: () -> Unit) {
        if (!BuildConfig.SPARK_PILOT) return ready()
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        if (auth.currentUser != null) return ready()
        auth.signInAnonymously()
            .addOnSuccessListener { ready() }
            .addOnFailureListener { onError("Test service unavailable. Check your internet connection.") }
    }

    private val secureRandom = SecureRandom()
    // Firebase's checked-in Android resources already specify the same database
    // URL. Use the configured instance so staging Auth, friends and rooms
    // cannot accidentally point to different projects.
    private val rooms = DroidLinkFirebase.database.getReference("rooms")
    private val protectedAdmission by lazy { FriendRoomAdmission(DroidLinkFirebase.database.reference) }
    private fun roomRef(code: String) = if (FriendPolicy.protectedCode(code))
        DroidLinkFirebase.database.getReference("friendRooms/$code") else rooms.child(code)
    private val valueListeners = mutableListOf<ValueRegistration>()
    private val childListeners = mutableListOf<ChildRegistration>()
    private val claimDisconnects = mutableMapOf<String, OnDisconnect>()

    fun createRoom(metadata: MultiplayerParticipantMetadata, onSuccess: (String) -> Unit, onError: (String) -> Unit, privateRoom: Boolean = false) {
        if (!SessionSecurityPolicy.validParticipantMetadata(metadata)) return onError("Invalid session metadata")
        if (privateRoom) {
            if (!BuildConfig.FRIENDS_ENABLED) return onError("Protected rooms are unavailable.")
            return protectedAdmission.create(metadata,onSuccess,onError)
        }
        prepareGuest(onError) { createRoomAttempt(0, metadata, onSuccess, onError) }
    }

    private fun createRoomAttempt(attempt: Int, metadata: MultiplayerParticipantMetadata, onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        val code = secureRandom.nextInt(900_000).plus(100_000).toString()
        rooms.child(code).runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.value != null) return Transaction.abort()
                data.value = mapOf(
                    "status" to "waiting",
                    "createdAt" to ServerValue.TIMESTAMP,
                    "maxRemotePlayers" to RemotePlayerSlots.MAX_REMOTE_PLAYERS,
                    "appVersion" to metadata.appVersion,
                    "protocolVersion" to metadata.protocolVersion
                )
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                when {
                    error != null -> onError(error.message)
                    committed -> { Log.d(TAG, "Firebase room created: $code maxPlayers=${RemotePlayerSlots.MAX_TOTAL_PLAYERS}"); onSuccess(code) }
                    attempt < 4 -> createRoomAttempt(attempt + 1, metadata, onSuccess, onError)
                    else -> onError("Could not allocate a unique room code")
                }
            }
        })
    }

    fun claimRemoteSlot(code: String, joinerId: String, metadata: MultiplayerParticipantMetadata, onSuccess: (RemoteSlotAssignment) -> Unit, onError: (String) -> Unit, invite: FriendInvite? = null, recovery: Boolean = false) {
        if (!SessionSecurityPolicy.validRoomCode(code) || joinerId.isBlank() || !SessionSecurityPolicy.validParticipantMetadata(metadata)) {
            return onError("Invalid join request")
        }
        if (FriendPolicy.protectedCode(code)) return protectedAdmission.claim(code,joinerId,metadata,invite,recovery,onSuccess,onError)
        if (invite != null) return onError("Invalid private invitation")
        prepareGuest(onError) { claimGuest(code,joinerId,metadata,onSuccess,onError) }
    }

    private fun claimGuest(code: String, joinerId: String, metadata: MultiplayerParticipantMetadata,
                           onSuccess: (RemoteSlotAssignment) -> Unit, onError: (String) -> Unit) {
        rooms.child(code).get().addOnSuccessListener { room ->
            if (!room.exists()) return@addOnSuccessListener onError("Room not found")
            val createdAt = room.child("createdAt").getValue(Long::class.java) ?: 0L
            if (!SessionSecurityPolicy.fresh(createdAt)) return@addOnSuccessListener onError("Room expired")
            if (room.child("status").getValue(String::class.java) !in setOf("waiting", "connected")) {
                return@addOnSuccessListener onError("Room is unavailable")
            }
            val compatibility = MultiplayerCompatibility.evaluate(
                localAppVersion = metadata.appVersion,
                localProtocolVersion = metadata.protocolVersion,
                remoteAppVersion = room.child("appVersion").getValue(String::class.java),
                remoteProtocolVersion = room.child("protocolVersion").getValue(Long::class.java)?.toInt()
            )
            if (compatibility != CompatibilityResult.COMPATIBLE) {
                Log.w(TAG, "MULTIPLAYER_VERSION_REJECTED: reason=$compatibility")
                return@addOnSuccessListener onError("Version Mismatch")
            }
            claimAvailableSlot(code, joinerId, metadata, onSuccess, onError)
        }.addOnFailureListener { onError(it.message ?: "Firebase lookup failed") }
    }

    private fun claimAvailableSlot(code: String, joinerId: String, metadata: MultiplayerParticipantMetadata, onSuccess: (RemoteSlotAssignment) -> Unit, onError: (String) -> Unit) {
        val claims = rooms.child(code).child("claims")
        var assignedSlot: Int? = null
        var retainedExistingAssignment = false
        claims.runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                assignedSlot = null
                retainedExistingAssignment = false
                val claimedBySlot = buildMap<Int, String?> {
                    RemotePlayerSlots.activeRemoteSlots.forEach { slot ->
                        val claim = data.child(slot.toString())
                        if (claim.value != null) put(slot, claim.child("joinerId").getValue(String::class.java))
                    }
                }
                val slot = RemotePlayerSlots.authoritativeSlotFor(joinerId, claimedBySlot) ?: return Transaction.abort()
                retainedExistingAssignment = claimedBySlot[slot] == joinerId
                if (!retainedExistingAssignment) {
                    data.child(slot.toString()).value = mapOf(
                        "joinerId" to joinerId,
                        "claimedAt" to System.currentTimeMillis(),
                        "appVersion" to metadata.appVersion,
                        "protocolVersion" to metadata.protocolVersion
                    )
                }
                // Publish the profile in the same transaction as slot ownership so the
                // host never has to wait for a second, best-effort metadata write.
                data.child(slot.toString()).child("displayName").value =
                    ProfilePolicy.normalizeDisplayName(metadata.displayName, "Player $slot")
                assignedSlot = slot
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                val slot = assignedSlot
                when {
                    error != null -> onError(error.message)
                    !committed || slot == null -> onError("Session is full (Host + Player 2 + Player 3 + Player 4)")
                    else -> {
                        val claimRef = claims.child(slot.toString())
                        val disconnect = claimRef.onDisconnect()
                        disconnect.removeValue()
                            .addOnSuccessListener {
                                claimDisconnects[joinerId] = disconnect
                                rooms.child(code).child("status").setValue("connected")
                                val ownership = if (retainedExistingAssignment) "retained" else "new-lowest-available"
                                Log.d(TAG, "REMOTE_SLOT_ASSIGNED: slot=P$slot ownership=$ownership")
                                val assignment = RemoteSlotAssignment(slot, joinerId)
                                onSuccess(assignment)
                            }
                            .addOnFailureListener { failure ->
                                Log.w(TAG, "P$slot onDisconnect registration failed", failure)
                                releaseRemoteSlot(code, RemoteSlotAssignment(slot, joinerId))
                                onError("Could not protect the player slot from a stale disconnect")
                            }
                    }
                }
            }
        })
    }

    private fun claimOwner(joinerId: String) = "claim-$joinerId"

    /**
     * Restores this player's own seat after a dropped signaling connection. The server deletes the
     * claim through onDisconnect, which then has to be registered again. Protected rooms are left
     * alone because their rules do not allow a consumed invitation to claim a second time.
     */
    fun keepGuestClaim(code: String, assignment: RemoteSlotAssignment, metadata: MultiplayerParticipantMetadata) {
        if (!SessionSecurityPolicy.validRoomCode(code) || FriendPolicy.protectedCode(code)) return
        val owner = claimOwner(assignment.joinerId)
        val claim = rooms.child(code).child("claims").child(assignment.playerSlot.toString())
        var held = false
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.exists()) { held = snapshot.child("joinerId").getValue(String::class.java) == assignment.joinerId; return }
                if (!held) return
                held = false
                // A closed room must stay closed. Writing a claim would bring back an empty shell of it.
                rooms.child(code).child("createdAt").get().addOnSuccessListener { created ->
                    if (created.exists() && valueListeners.any { it.owner == owner }) restoreClaim(claim, assignment, metadata, owner)
                }
            }
            override fun onCancelled(error: DatabaseError) { Log.w(TAG, "P${assignment.playerSlot} claim watch stopped: ${error.message}") }
        }
        valueListeners += ValueRegistration(owner, claim, listener)
        claim.addValueEventListener(listener)
    }

    private fun restoreClaim(claim: DatabaseReference, assignment: RemoteSlotAssignment, metadata: MultiplayerParticipantMetadata, owner: String) {
        claim.runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.value != null && data.child("joinerId").getValue(String::class.java) != assignment.joinerId) return Transaction.abort()
                if (data.value == null) data.value = mapOf(
                    "joinerId" to assignment.joinerId,
                    "claimedAt" to System.currentTimeMillis(),
                    "appVersion" to metadata.appVersion,
                    "protocolVersion" to metadata.protocolVersion,
                    "displayName" to ProfilePolicy.normalizeDisplayName(metadata.displayName, "Player ${assignment.playerSlot}")
                )
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                Log.w(TAG, "P${assignment.playerSlot} CLAIM_RESTORED: committed=$committed error=${error?.message ?: "none"}")
                if (error != null || !committed) return
                // The player may have left while this was in flight.
                if (valueListeners.none { it.owner == owner }) { claim.removeValue(); return }
                val disconnect = claim.onDisconnect()
                claimDisconnects[assignment.joinerId] = disconnect
                disconnect.removeValue()
            }
        }, false)
    }

    fun releaseRemoteSlot(code: String, assignment: RemoteSlotAssignment, recovery: Boolean = false) {
        if (!SessionSecurityPolicy.validRoomCode(code) || !SessionSecurityPolicy.validRemoteSlot(assignment.playerSlot)) return
        if (FriendPolicy.protectedCode(code)) return protectedAdmission.release(code,assignment,recovery)
        stopListening(claimOwner(assignment.joinerId))
        claimDisconnects.remove(assignment.joinerId)?.cancel()
        val claim = rooms.child(code).child("claims").child(assignment.playerSlot.toString())
        claim.runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                // A cold transaction starts with null. Let the server supply its current
                // value and retry before deciding whether this player still owns the slot.
                if (data.value != null && data.child("joinerId").getValue(String::class.java) != assignment.joinerId)
                    return Transaction.abort()
                data.value = null
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (error != null) Log.w(TAG, "P${assignment.playerSlot} slot release failed: ${error.message}")
                else Log.d(TAG, "REMOTE_SLOT_RELEASED: slot=P${assignment.playerSlot} committed=$committed")
            }
        })
    }

    fun listenForRemoteClaims(code: String, owner: String, onJoined: (RemoteParticipantClaim) -> Unit, onLeft: (RemoteParticipantClaim) -> Unit, onError: (String) -> Unit) {
        if (!SessionSecurityPolicy.validRoomCode(code)) return onError("Invalid room code")
        val query = roomRef(code).child("claims")
        val known = mutableMapOf<Int, RemoteParticipantClaim>()
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = updateClaim(snapshot)
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = updateClaim(snapshot)
            override fun onChildRemoved(snapshot: DataSnapshot) {
                val slot = snapshot.key?.toIntOrNull()?.takeIf(SessionSecurityPolicy::validRemoteSlot) ?: return
                val removed = known.remove(slot) ?: claimFromSnapshot(slot, snapshot) ?: return
                Log.d(TAG, "P$slot claim removed: room=$code")
                onLeft(removed)
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onCancelled(error: DatabaseError) = onError(error.message)

            private fun updateClaim(snapshot: DataSnapshot) {
                val slot = snapshot.key?.toIntOrNull()?.takeIf(SessionSecurityPolicy::validRemoteSlot) ?: return
                val claim = claimFromSnapshot(slot, snapshot) ?: return
                val previous = known.put(slot, claim)
                if (previous != null && previous.joinerId != claim.joinerId) onLeft(previous)
                if (previous != claim) {
                    Log.d(TAG, "P$slot claim observed: room=$code")
                    onJoined(claim)
                }
            }

            private fun claimFromSnapshot(slot: Int, snapshot: DataSnapshot): RemoteParticipantClaim? {
                val joinerId = snapshot.child("joinerId").getValue(String::class.java) ?: return null
                val displayName = ProfilePolicy.normalizeDisplayName(
                    snapshot.child("displayName").getValue(String::class.java),
                    "Player $slot"
                )
                return RemoteParticipantClaim(slot, joinerId, displayName)
            }
        }
        query.addChildEventListener(listener)
        childListeners += ChildRegistration(owner, query, listener)
        Log.d(TAG, "Remote claim listener registered: room=$code owner=$owner")
    }

    fun saveOffer(code: String, slot: Int, sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        saveSdp(code, slot, "offer", sdp, onSuccess, onError)

    fun saveAnswer(code: String, slot: Int, sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        saveSdp(code, slot, "answer", sdp, onSuccess, onError)

    private fun saveSdp(code: String, slot: Int, name: String, sdp: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!validSignalTarget(code, slot) || name !in setOf("offer", "answer") || !SessionSecurityPolicy.validSdp(sdp)) {
            return onError("Invalid WebRTC description")
        }
        slotRef(code, slot).child(name).setValue(sdp)
            .addOnSuccessListener { Log.d(TAG, "P$slot Firebase $name stored: room=$code"); onSuccess() }
            .addOnFailureListener { onError(it.message ?: "Failed to save $name") }
    }

    fun listenForOffer(code: String, slot: Int, owner: String, onOffer: (String) -> Unit, onError: (String) -> Unit) =
        listenForSdp(code, slot, owner, "offer", onOffer, onError)

    fun listenForAnswer(code: String, slot: Int, owner: String, onAnswer: (String) -> Unit, onError: (String) -> Unit) =
        listenForSdp(code, slot, owner, "answer", onAnswer, onError)

    private fun listenForSdp(code: String, slot: Int, owner: String, name: String, onSdp: (String) -> Unit, onError: (String) -> Unit) {
        if (!validSignalTarget(code, slot)) return onError("Invalid signaling listener")
        val query = slotRef(code, slot).child(name)
        var delivered: String? = null
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sdp = snapshot.getValue(String::class.java) ?: return
                if (sdp == delivered) return
                if (!SessionSecurityPolicy.validSdp(sdp)) return onError("Invalid WebRTC $name")
                delivered = sdp
                Log.d(TAG, "P$slot $name received: room=$code")
                onSdp(sdp)
            }
            override fun onCancelled(error: DatabaseError) = onError(error.message)
        }
        query.addValueEventListener(listener)
        valueListeners += ValueRegistration(owner, query, listener)
        Log.d(TAG, "P$slot $name listener registered: room=$code owner=$owner")
    }

    fun saveIceCandidate(code: String, slot: Int, side: String, candidate: String, sdpMid: String?, sdpMLineIndex: Int, onError: (String) -> Unit) {
        if (!validSignalTarget(code, slot) || !SessionSecurityPolicy.validSide(side) || !SessionSecurityPolicy.validIce(candidate, sdpMid, sdpMLineIndex)) {
            onError("Invalid ICE candidate")
            return
        }
        val data = mapOf("candidate" to candidate, "sdpMid" to sdpMid, "sdpMLineIndex" to sdpMLineIndex, "createdAt" to ServerValue.TIMESTAMP)
        slotRef(code, slot).child("${side}Candidates").push().setValue(data)
            .addOnSuccessListener { Log.d(TAG, "P$slot ICE candidate stored: room=$code side=$side") }
            .addOnFailureListener { onError(it.message ?: "Failed to save ICE candidate") }
    }

    fun listenForIceCandidates(code: String, slot: Int, side: String, owner: String, onCandidate: (String, String?, Int) -> Unit, onError: (String) -> Unit) {
        if (!validSignalTarget(code, slot) || !SessionSecurityPolicy.validSide(side)) return onError("Invalid ICE listener")
        val query = slotRef(code, slot).child("${side}Candidates")
        val delivered = HashSet<String>()
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                if (delivered.size >= SessionSecurityPolicy.MAX_PENDING_ICE) {
                    Log.w(TAG, "P$slot ICE candidate limit reached; extra signaling ignored")
                    return
                }
                val candidate = snapshot.child("candidate").getValue(String::class.java) ?: return
                val mid = snapshot.child("sdpMid").getValue(String::class.java)
                val line = snapshot.child("sdpMLineIndex").getValue(Long::class.java)?.toInt() ?: return
                val createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: return
                if (!SessionSecurityPolicy.fresh(createdAt) || !SessionSecurityPolicy.validIce(candidate, mid, line) || !delivered.add("$mid|$line|$candidate")) {
                    Log.w(TAG, "P$slot malformed, stale, or duplicate ICE candidate ignored")
                    return
                }
                Log.d(TAG, "P$slot ICE candidate received: room=$code side=$side")
                onCandidate(candidate, mid, line)
            }
            override fun onCancelled(error: DatabaseError) = onError(error.message)
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onChildRemoved(snapshot: DataSnapshot) = Unit
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit
        }
        query.addChildEventListener(listener)
        childListeners += ChildRegistration(owner, query, listener)
        Log.d(TAG, "P$slot ICE listener registered: room=$code side=$side owner=$owner")
    }

    fun clearSlotSignaling(code: String, slot: Int, onComplete: () -> Unit = {}) {
        if (!validSignalTarget(code, slot)) return onComplete()
        slotRef(code, slot).removeValue().addOnCompleteListener {
            Log.d(TAG, "P$slot signaling cleared: success=${it.isSuccessful}")
            onComplete()
        }
    }

    fun stopListening(owner: String) {
        valueListeners.filter { it.owner == owner }.forEach { it.query.removeEventListener(it.listener) }
        childListeners.filter { it.owner == owner }.forEach { it.query.removeEventListener(it.listener) }
        valueListeners.removeAll { it.owner == owner }
        childListeners.removeAll { it.owner == owner }
        Log.d(TAG, "Firebase signaling listeners removed: owner=$owner")
    }

    fun stopListening() {
        valueListeners.forEach { it.query.removeEventListener(it.listener) }
        childListeners.forEach { it.query.removeEventListener(it.listener) }
        valueListeners.clear()
        childListeners.clear()
        Log.d(TAG, "All Firebase signaling listeners removed")
    }

    fun deleteRoom(code: String) {
        if (!SessionSecurityPolicy.validRoomCode(code)) return
        if (FriendPolicy.protectedCode(code)) return protectedAdmission.delete(code)
        rooms.child(code).removeValue().addOnCompleteListener { Log.d(TAG, "Host room removed: success=${it.isSuccessful}") }
    }

    private fun validSignalTarget(code: String, slot: Int) =
        SessionSecurityPolicy.validRoomCode(code) && SessionSecurityPolicy.validRemoteSlot(slot)

    private fun slotRef(code: String, slot: Int) = roomRef(code).child("slots").child(slot.toString())
}
