package com.droidlink.app

import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

/**
 * Social data is isolated from the existing room signaling. Firebase anonymous
 * credentials, not display names or device serials, identify players.
 */
class FriendsRepository(private val onState: (FriendState) -> Unit) {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseDatabase.getInstance("https://droidlink-4142e-default-rtdb.firebaseio.com") }
    private val root get() = db.reference
    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<Pair<Query, ValueEventListener>>()
    private var state = FriendState()
    private var incoming = emptyList<FriendRelationship>()
    private var outgoing = emptyList<FriendRelationship>()
    private var rawInvites = emptyList<FriendInvite>()
    private var names = mutableMapOf<String, String>()
    private var presence = mutableMapOf<String, Long>()
    private var started = false
    private var closed = false
    private var connected = false
    private var active = true
    private var clockOffset = 0L
    private var currentName = "Player"
    private var refreshEpoch = 0

    private fun publish(next: FriendState) {
        if (closed) return
        state = next
        onState(next)
    }

    private fun status(message: String) = publish(state.copy(status = message, loading = false))
    private fun now() = System.currentTimeMillis() + clockOffset

    fun start(displayName: String) {
        currentName = ProfilePolicy.normalizeDisplayName(displayName)
        if (closed || started || state.loading) return
        publish(state.copy(loading = true, status = "Connecting to friends..."))
        runCatching {
            val existing = auth.currentUser
            if (existing != null) register(existing.uid)
            else auth.signInAnonymously().addOnSuccessListener { result ->
                val id = result.user?.uid
                if (id == null) status("Could not create friend profile") else register(id)
            }.addOnFailureListener { status("Friends sign-in unavailable. Please try again.") }
        }.onFailure { status("Friends service unavailable. Please try again.") }
    }

    private fun register(id: String) {
        if (closed || started) return
        if (!FriendPolicy.validId(id)) { status("Unsupported friend ID"); return }
        // Don't enable the UI until the server confirms the profile registration.
        root.child("friendProfiles").child(id).setValue(mapOf("displayName" to currentName))
            .addOnSuccessListener {
                if (closed || started) return@addOnSuccessListener
                started = true
                publish(state.copy(id = id, loading = false, status = ""))
                observe(root.child("friendRequests").orderByChild("sender").equalTo(id)) { outgoing = relationships(it); refresh() }
                observe(root.child("friendRequests").orderByChild("recipient").equalTo(id)) { incoming = relationships(it); refresh() }
                observe(root.child("friendInvites").child(id)) { snapshot ->
                    rawInvites = snapshot.children.mapNotNull { child ->
                        val sender = child.key ?: return@mapNotNull null
                        val code = child.child("roomCode").getValue(String::class.java) ?: return@mapNotNull null
                        val timestamp = child.child("createdAt").getValue(Long::class.java) ?: return@mapNotNull null
                        if (!FriendPolicy.validId(sender) || !SessionSecurityPolicy.validRoomCode(code)) null
                        else FriendInvite(sender, code, timestamp)
                    }
                    refresh()
                }
                observe(root.child("friendBlocks").child(id)) { snapshot ->
                    publish(state.copy(blocked = snapshot.children.mapNotNull { it.key }.toSet()))
                    refresh()
                }
                observe(db.getReference(".info/serverTimeOffset")) { clockOffset = it.getValue(Long::class.java) ?: 0L; render() }
                observe(db.getReference(".info/connected")) {
                    connected = it.getValue(Boolean::class.java) == true
                    if (connected && active) {
                        val ref = root.child("friendPresence").child(id)
                        ref.onDisconnect().removeValue().addOnSuccessListener { if (!closed && active && connected) heartbeat() }
                    } else if (!connected) render()
                }
                handler.post(refreshTask)
            }.addOnFailureListener { status("Friends service is not enabled or the network is unavailable. Room codes still work.") }
    }

    private fun observe(query: Query, callback: (DataSnapshot) -> Unit) {
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { if (!closed) callback(snapshot) }
            override fun onCancelled(error: DatabaseError) { status("Friends data unavailable. Check your connection.") }
        }
        listeners += query to l
        query.addValueEventListener(l)
    }

    private fun relationships(snapshot: DataSnapshot) = snapshot.children.mapNotNull {
        val sender = it.child("sender").getValue(String::class.java) ?: return@mapNotNull null
        val recipient = it.child("recipient").getValue(String::class.java) ?: return@mapNotNull null
        val status = it.child("status").getValue(String::class.java) ?: return@mapNotNull null
        if (!FriendPolicy.canRequest(sender, recipient) || status !in setOf("pending", "accepted")) null
        else FriendRelationship(sender, recipient, status)
    }

    private fun allEdges() = (incoming + outgoing).distinctBy { it.key }

    private fun render() {
        val self = state.id
        val entries = allEdges().filter { it.other(self) !in state.blocked }.map { edge ->
            val other = edge.other(self)
            FriendEntry(edge, names[other] ?: "Player", connected && edge.status == "accepted" &&
                FriendPolicy.fresh(presence[other] ?: 0L, now(), FriendPolicy.PRESENCE_TTL_MS))
        }.sortedWith(compareBy<FriendEntry> { it.relationship.status != "accepted" }.thenBy { !it.online }.thenBy { it.displayName })
        val invites = rawInvites.filter { it.sender !in state.blocked && FriendPolicy.fresh(it.createdAt, now(), FriendPolicy.INVITE_TTL_MS) &&
            entries.any { entry -> entry.relationship.status == "accepted" && entry.relationship.other(self) == it.sender } }
            .map { it.copy(displayName = names[it.sender] ?: "Player") }
        publish(state.copy(entries = entries, invites = invites))
    }

    private fun refresh() {
        if (!started || closed) return
        val epoch = ++refreshEpoch
        val ids = allEdges().map { it.other(state.id) }.filter { it !in state.blocked }.distinct()
        names.keys.retainAll(ids.toSet())
        presence.keys.retainAll(ids.toSet())
        render()
        ids.forEach { id ->
            root.child("friendProfiles").child(id).get().addOnSuccessListener {
                if (!closed && epoch == refreshEpoch) {
                    names[id] = ProfilePolicy.normalizeDisplayName(it.child("displayName").getValue(String::class.java))
                    render()
                }
            }
            if (allEdges().any { it.other(state.id) == id && it.status == "accepted" }) {
                root.child("friendPresence").child(id).get()
                    .addOnSuccessListener { if (!closed && epoch == refreshEpoch) { presence[id] = it.getValue(Long::class.java) ?: 0L; render() } }
                    .addOnFailureListener { if (!closed && epoch == refreshEpoch) { presence.remove(id); render() } }
            }
        }
    }

    private fun heartbeat() {
        if (started && active && connected && !closed) root.child("friendPresence").child(state.id).setValue(ServerValue.TIMESTAMP)
    }

    private val refreshTask = object : Runnable {
        override fun run() {
            if (closed) return
            if (active) { heartbeat(); refresh() }
            handler.postDelayed(this, 20_000L)
        }
    }

    fun setActive(value: Boolean) {
        if (closed || active == value) return
        active = value
        if (!started) return
        val ref = root.child("friendPresence").child(state.id)
        if (value && connected) ref.onDisconnect().removeValue().addOnSuccessListener { heartbeat(); refresh() }
        else if (!value) ref.removeValue()
    }

    fun updateName(name: String) {
        currentName = ProfilePolicy.normalizeDisplayName(name)
        if (started && !closed) root.child("friendProfiles").child(state.id).child("displayName").setValue(currentName)
            .addOnFailureListener { status("Friend profile name sync failed. Your local profile is saved.") }
    }

    fun addFriend(rawId: String) {
        val other = rawId.trim()
        val self = state.id
        if (!started || !FriendPolicy.canRequest(self, other)) return status("Enter another player's complete Friend ID")
        if (other in state.blocked) return status("Unblock this player first")
        if (allEdges().any { it.other(self) == other }) return status("This player is already in your friends or requests")
        root.child("friendProfiles").child(other).get().addOnSuccessListener {
            if (closed) return@addOnSuccessListener
            if (!it.exists()) { status("Friend ID not found"); return@addOnSuccessListener }
            root.child("friendRequests").child(FriendPolicy.requestKey(self, other))
                .setValue(mapOf("sender" to self, "recipient" to other, "status" to "pending"))
                .addOnSuccessListener { status("Friend request sent") }
                .addOnFailureListener { status("Request could not be sent. It may already exist or be blocked.") }
        }.addOnFailureListener { status("Could not find this player") }
    }

    fun accept(edge: FriendRelationship) {
        if (!started || edge.recipient != state.id || edge.status != "pending") return
        root.child("friendRequests").child(edge.key).child("status").setValue("accepted")
            .addOnSuccessListener { status("Friend added") }.addOnFailureListener { status("Request could not be accepted") }
    }

    fun remove(edge: FriendRelationship) {
        if (!started || state.id !in setOf(edge.sender, edge.recipient)) return
        root.child("friendRequests").child(edge.key).removeValue()
            .addOnSuccessListener { status("Removed") }.addOnFailureListener { status("Could not remove friend/request") }
    }

    fun block(other: String) {
        if (!started || !FriendPolicy.canRequest(state.id, other)) return
        root.child("friendBlocks").child(state.id).child(other).setValue(true).addOnSuccessListener {
            allEdges().filter { it.other(state.id) == other }.forEach { remove(it) }
            root.child("friendInvites").child(state.id).child(other).removeValue()
            status("Player blocked")
        }.addOnFailureListener { status("Could not block player") }
    }

    fun unblock(other: String) {
        if (!started || other !in state.blocked) return
        root.child("friendBlocks").child(state.id).child(other).removeValue()
            .addOnSuccessListener { status("Player unblocked") }.addOnFailureListener { status("Could not unblock player") }
    }

    fun invite(other: String, code: String) {
        if (!started || !SessionSecurityPolicy.validRoomCode(code) ||
            allEdges().none { it.other(state.id) == other && it.status == "accepted" }) return status("Start a room and select a friend first")
        root.child("friendInvites").child(other).child(state.id)
            .setValue(mapOf("roomCode" to code, "createdAt" to ServerValue.TIMESTAMP))
            .addOnSuccessListener { status("Game invite sent") }.addOnFailureListener { status("Invite could not be sent") }
    }

    fun acceptInvite(invite: FriendInvite, onJoin: (String) -> Unit) {
        if (!started || closed || !FriendPolicy.fresh(invite.createdAt, now(), FriendPolicy.INVITE_TTL_MS) ||
            state.invites.none { it.sender == invite.sender && it.roomCode == invite.roomCode && it.createdAt == invite.createdAt }) {
            status("Invitation expired or no longer available")
            return
        }
        root.child("friendInvites").child(state.id).child(invite.sender).runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.child("roomCode").getValue(String::class.java) != invite.roomCode ||
                    data.child("createdAt").getValue(Long::class.java) != invite.createdAt) return Transaction.abort()
                data.value = null
                return Transaction.success(data)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (closed) return
                if (error != null || !committed) status("Invite changed or could not be accepted")
                else onJoin(invite.roomCode)
            }
        })
    }

    fun dismissInvite(sender: String, onDone: () -> Unit = {}) {
        if (!started || !FriendPolicy.validId(sender)) return
        root.child("friendInvites").child(state.id).child(sender).removeValue()
            .addOnSuccessListener { onDone() }.addOnFailureListener { status("Could not dismiss invitation") }
    }

    fun close() {
        if (closed) return
        closed = true
        handler.removeCallbacksAndMessages(null)
        listeners.forEach { (query, listener) -> query.removeEventListener(listener) }
        listeners.clear()
        if (started) root.child("friendPresence").child(state.id).removeValue()
    }
}
