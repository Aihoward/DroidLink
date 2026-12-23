package com.droidlink.app

import androidx.core.content.edit
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.util.UUID

/** One owner per activity. Release cannot initialize any social SDK through this repository. */
class FriendsRepository(
    authSource: () -> FirebaseAuth = { FirebaseAuth.getInstance() },
    databaseSource: () -> FirebaseDatabase = { DroidLinkFirebase.database },
    private val alertHistory: android.content.SharedPreferences? = null,
    private val onState: (FriendState) -> Unit
) {
    private val auth by lazy(authSource)
    private val db by lazy(databaseSource)
    private val root get() = db.reference
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val subscriptions = mutableMapOf<String, Pair<Query, ValueEventListener>>()
    private val pages = mutableListOf<String>()
    private val blockPages = mutableListOf<String>()
    private val names = mutableMapOf<String, String>()
    private val sessions = mutableMapOf<String, List<Pair<String,Long>>>()
    private var edges = emptyList<FriendRelationship>()
    private var state = FriendState()
    private val me get() = state.id
    private var generation = 0
    private companion object { const val SIGN_IN_READS = 7 }
    private var revision = 0L
    private var offset = 0L
    private var foreground = true
    private var menu = false
    private var roster = false
    private var activity = "busy"
    private var connection: DatabaseReference? = null
    private var heartbeat: Job? = null
    private var expiry: Job? = null
    private var closed = false
    private fun now() = System.currentTimeMillis() + offset

    private fun publish(next: FriendState) {
        if (closed || state == next) return
        state = next
        onState(next)
    }
    private fun status(message: String) = publish(state.copy(status = message))

    private fun command(failure: String, needsUser: Boolean = true, work: suspend () -> String) {
        if (!BuildConfig.FRIENDS_ENABLED || closed || state.loading) return
        if (needsUser && (me.isEmpty() || auth.currentUser?.uid != me || !state.connected))
            return status("Reconnect to Friends and try again.")
        val epoch = generation
        publish(state.copy(loading = true, status = ""))
        scope.launch {
            val message = try {
                withTimeout(15_000L) { work() }
            } catch (_: TimeoutCancellationException) {
                android.util.Log.w("DroidLink", "FRIENDS_COMMAND: no answer connected=${state.connected}")
                "No confirmation yet. Check your connection and refresh before retrying."
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseAuthUserCollisionException) {
                "That email belongs to another account. Your current Friend ID is unchanged."
            } catch (e: Exception) {
                // Type and message only. Never log addresses, passwords or tokens.
                android.util.Log.w("DroidLink", "FRIENDS_COMMAND: failed type=${e.javaClass.simpleName} message=${e.message}")
                failure
            }
            if (epoch == generation) publish(state.copy(loading = false, status = message))
        }
    }

    fun start(displayName: String, restoreOnly: Boolean = false) {
        if (!BuildConfig.FRIENDS_ENABLED || me.isNotEmpty() || closed) return
        if (restoreOnly && auth.currentUser == null) return
        command("Friends unavailable. Room codes still work.", false) {
            val user = auth.currentUser ?: requireNotNull(auth.signInAnonymously().await().user)
            android.util.Log.d("DroidLink", "FRIENDS_CONNECT: signed in")
            register(user, displayName).also { android.util.Log.d("DroidLink", "FRIENDS_CONNECT: ready") }
        }
    }

    /**
     * An open database connection learns about a new sign-in a moment later. Until then the rules treat
     * this player as signed out, so a denied first read is not final.
     */
    private suspend fun readAfterSignIn(ref: DatabaseReference): DataSnapshot {
        repeat(SIGN_IN_READS) {
            try { return ref.get().await() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.d("DroidLink", "FRIENDS_CONNECT: profile not readable yet, attempt=${it + 1}")
                delay(200L * (it + 1))
            }
        }
        return ref.get().await()
    }

    private suspend fun register(user: FirebaseUser, localName: String): String {
        val id = user.uid
        require(FriendPolicy.validId(id))
        val profile = root.child("friendProfiles/$id")
        val existing = readAfterSignIn(profile)
        val name = ProfilePolicy.normalizeDisplayName(existing.child("displayName").value as? String ?: localName)
        revision = existing.child("revision").asLong()
        if (revision == 0L) {
            profile.updateChildren(mapOf("displayName" to name, "revision" to 1L)).await()
            revision = 1
        }
        check(auth.currentUser?.uid == id)
        alertHistory?.getString(id, null)?.split('|')?.takeLast(128)?.let { reviewed.addAll(it) }
        publish(state.copy(id = id, profileName = name, linked = !user.isAnonymous, verified = user.isEmailVerified,
            handle = existing.child("handle").value as? String ?: ""))
        observe("clock", db.getReference(".info/serverTimeOffset")) {
            offset = it.asLong()
            render()
            updateAlerts()
        }
        observe("self", profile) {
            storedName = it.child("displayName").value as? String ?: ""
            revision = it.child("revision").asLong()
            publish(state.copy(profileName = ProfilePolicy.normalizeDisplayName(it.child("displayName").value as? String),
                handle = it.child("handle").value as? String ?: ""))
            syncDirectory()
        }
        observe("prefs", root.child("friendPrefs/$id")) {
            publish(state.copy(preferences = it.children.associate { p -> p.key!! to (p.value == true) }))
            preferencesLoaded = true
            syncDirectory()
            syncPresence()
            updateAlerts()
        }
        observe("network", db.getReference(".info/connected")) {
            val connected = it.value == true
            publish(state.copy(connected = connected))
            if (!connected) { stopPresence(); sessions.clear(); render() }
            else if (foreground && roster) refresh()
            syncPresence()
            updateAlerts()
        }
        syncPages()
        return if (name == localName) "" else "Your linked name is $name. Save your local name in Profile to change it."
    }

    fun signIn(email: String, password: String, localName: String) {
        if (me.isNotEmpty()) return
        command("Sign-in failed. Check your email and password.", false) {
            val user = requireNotNull(auth.signInWithEmailAndPassword(email.trim(), password).await().user)
            register(user, localName)
        }
    }

    fun link(email: String, password: String) {
        if (state.linked) return
        command("Link failed. Check your email and use a stronger password.") {
            val user = requireNotNull(auth.currentUser)
            user.linkWithCredential(EmailAuthProvider.getCredential(email.trim(), password)).await()
            check(user.uid == me)
            publish(state.copy(linked = true, verified = user.isEmailVerified))
            verificationMessage(user)
        }
    }

    private suspend fun verificationMessage(user: FirebaseUser): String {
        return try {
            user.sendEmailVerification().await()
            if (BuildConfig.FRIENDS_LOCAL) "Account linked. Check the local Auth emulator for your verification link."
            else "Account linked. Check your email for a verification link."
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Account linked. Retry verification." }
    }

    fun verify(resend: Boolean) = command("Could not refresh verification.") {
        val user = requireNotNull(auth.currentUser)
        user.reload().await()
        publish(state.copy(verified = user.isEmailVerified))
        when {
            user.isEmailVerified -> "Email verified."
            resend -> verificationMessage(user)
            else -> "Email verification is still pending."
        }
    }

    fun resetPassword(email: String) = command("Check the address and retry.", false) {
        auth.sendPasswordResetEmail(email.trim()).await()
        if (BuildConfig.FRIENDS_LOCAL) "For a registered address, check the Auth emulator for a reset link."
        else "If registered, check your email for a password reset link."
    }

    fun signOut() {
        if (closed || !BuildConfig.FRIENDS_ENABLED || state.loading || !menu) return
        clear()
        auth.signOut()
        publish(FriendState(status = "Signed out of Friends. Local profile retained."))
    }

    fun updateName(name: String) {
        if (me.isEmpty()) return
        if (state.loading) return status("Saved locally. Save again when Friends is ready to sync.")
        command("Saved locally. Your linked name changed or is unavailable. Refresh Friends before retrying.") {
            val next = ProfilePolicy.normalizeDisplayName(name)
            root.child("friendProfiles/$me").updateChildren(mapOf("displayName" to next, "revision" to revision+1)).await()
            publish(state.copy(profileName = next))
            "Friend name saved."
        }
    }

    fun reserveHandle(input: String) {
        val handle = FriendPolicy.handle(input) ?: return status("Use 3–20 letters, digits or underscores, starting with a letter.")
        if (state.handle.isNotEmpty()) return
        command("That handle is unavailable.") {
            root.updateChildren(mapOf("friendHandles/$handle" to me,"friendProfiles/$me/handle" to handle)).await()
            publish(state.copy(handle = handle))
            "Handle saved."
        }
    }

    fun preference(key: String, value: Boolean) = command("Setting could not be saved.") {
        root.child("friendPrefs/$me/$key").setValue(value).await()
        "Preference saved."
    }

    private var storedName = ""
    private var preferencesLoaded = false
    private var listed: Map<String, String>? = null

    /**
     * Keeps this player's entry in the name search current. Best effort: Friends works without it, and an
     * older database without the list simply refuses the write.
     */
    private fun syncDirectory() {
        if (closed || me.isEmpty() || !preferencesLoaded || storedName.isEmpty()) return
        val visible = state.enabled("requests") && state.enabled("search")
        val entry = if (!visible) emptyMap() else mapOf("name" to storedName, "key" to FriendPolicy.nameKey(storedName)) +
            (if (state.handle.isEmpty()) emptyMap() else mapOf("handle" to state.handle))
        if (entry == listed) return
        listed = entry
        root.child("friendDirectory/$me").setValue(entry.ifEmpty { null }).addOnFailureListener {
            android.util.Log.w("DroidLink", "FRIENDS_DIRECTORY: not updated message=${it.message}")
        }
    }

    fun clearSearch() = publish(state.copy(results = emptyList()))

    fun search(input: String) {
        FriendPolicy.nameTerm(input)?.let { return searchName(it) }
        val term = FriendPolicy.lookup(input) ?: return status("Enter a name, @handle or Friend ID.")
        clearSearch()
        command("Player unavailable. Check the ID or wait six seconds before searching again.") {
            root.child("friendSearch/$me").setValue(mapOf("at" to ServerValue.TIMESTAMP, "term" to term)).await()
            val id = if (term.startsWith("@")) root.child("friendHandles/"+term.drop(1)).get().await().value as String else term
            if (id == me) return@command "That is your Friend ID."
            check(FriendPolicy.canRequest(me,id))
            val profile = root.child("friendProfiles/$id").get().await()
            val name = profile.child("displayName").value as String
            publish(state.copy(results = listOf(FriendResult(id, ProfilePolicy.normalizeDisplayName(name),
                profile.child("handle").value as? String ?: ""))))
            ""
        }
    }

    private fun searchName(key: String) {
        clearSearch()
        command("Name search is unavailable. Wait six seconds and try again, or use their Friend ID.") {
            root.child("friendSearch/$me").setValue(mapOf("at" to ServerValue.TIMESTAMP, "term" to "~$key")).await()
            val found = root.child("friendDirectory").orderByChild("key").startAt(key).endAt(key + "\uf8ff")
                .limitToFirst(FriendPolicy.MAX_NAME_RESULTS).get().await().children.mapNotNull { entry ->
                    val id = entry.key?.takeIf { FriendPolicy.canRequest(me,it) && it !in state.blocked } ?: return@mapNotNull null
                    val name = entry.child("name").value as? String ?: return@mapNotNull null
                    FriendResult(id, ProfilePolicy.normalizeDisplayName(name), entry.child("handle").value as? String ?: "")
                }
            publish(state.copy(results = found))
            if (found.isEmpty()) "No player found with that name. They need this version of DroidLink and a connected Friends account. Their Friend ID always works."
            else ""
        }
    }

    fun addFriend(other: String) {
        if (!FriendPolicy.canRequest(me,other) || state.results.none { it.id == other }) return
        if (edges.any { it.other(me) == other }) return status("Already a friend or request.")
        command("Request unavailable. Check for an incoming request or wait a minute and retry.") {
            val quota = root.child("friendSends/$me").get().await()
            val since = quota.child("since").asLong()
            val reset = since == 0L || now() - since >= FriendPolicy.DAY_MS
            val count = if (reset) 1L else quota.child("count").asLong()+1
            if (count > FriendPolicy.MAX_REQUESTS) return@command "Daily request limit reached."
            val edge = mapOf("sender" to me,"recipient" to other,"status" to "pending",
                "createdAt" to ServerValue.TIMESTAMP, "updatedAt" to ServerValue.TIMESTAMP)
            val rate = mapOf("peer" to other,"count" to count,"at" to ServerValue.TIMESTAMP,
                "since" to if (reset) ServerValue.TIMESTAMP else since)
            root.updateChildren(pair(other,edge) + ("friendSends/$me" to rate)).await()
            clearSearch()
            "Friend request sent."
        }
    }

    private fun pair(other: String, value: Any?) = mapOf("friendLinks/$me/$other" to value,"friendLinks/$other/$me" to value)
    private fun unlink(other: String) = pair(other,null) + mapOf("friendInvites/$me/$other" to null,"friendInvites/$other/$me" to null)
    fun accept(edge: FriendRelationship) {
        if (edge.recipient != me || edge.status != "pending" || edge !in edges) return
        command("Request changed or unavailable.") {
            val accepted = edge.payload("accepted") + ("updatedAt" to ServerValue.TIMESTAMP)
            root.updateChildren(pair(edge.sender,accepted)).await()
            "Friend added."
        }
    }

    fun remove(edge: FriendRelationship) {
        if (edge !in edges) return
        val peer = edge.other(me)
        command("Relationship changed. Review the current list.") {
            val guard = mapOf("peer" to peer,"at" to ServerValue.TIMESTAMP,"createdAt" to edge.createdAt,"status" to edge.status)
            root.updateChildren(unlink(peer) + ("friendRemovals/$me" to guard)).await()
            "Removed."
        }
    }

    fun block(other: String) {
        if (!FriendPolicy.canRequest(me,other)) return
        command("Could not block player.") {
            root.updateChildren(unlink(other) + ("friendBlocks/$me/$other" to true)).await()
            clearSearch()
            "Player blocked."
        }
    }

    fun unblock(other: String) {
        if (other !in state.blocked) return
        command("Could not unblock player.") {
            root.child("friendBlocks/$me/$other").removeValue().await()
            "Player unblocked."
        }
    }

    private fun DataSnapshot.asLong() = (value as? Number)?.toLong() ?: 0L

    private fun observe(key: String, query: Query, error: () -> Unit = { status("Friends data unavailable.") },
                        callback: (DataSnapshot) -> Unit) {
        if (subscriptions.containsKey(key)) return
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (subscriptions[key]?.second === this) callback(snapshot)
            }
            override fun onCancelled(reason: DatabaseError) {
                if (subscriptions[key]?.second === this) { subscriptions.remove(key); error() }
            }
        }
        subscriptions[key] = query to listener
        query.addValueEventListener(listener)
    }

    private fun detach(key: String) {
        subscriptions.remove(key)?.let { (query,listener) -> query.removeEventListener(listener) }
    }

    fun surface(idle: Boolean, list: Boolean, status: String) {
        menu = idle
        roster = list
        activity = status
        syncPages()
        syncPresence()
    }

    fun setActive(value: Boolean) {
        foreground = value
        syncPages()
        syncPresence()
    }

    private fun stopPresence() {
        heartbeat?.cancel()
        heartbeat = null
        connection?.removeValue()
        connection = null
    }

    private fun syncPresence() {
        if (closed || me.isEmpty()) return
        if (!state.connected || !state.enabled("visible") || (!foreground && activity != "hosting")) {
            stopPresence()
            return
        }
        heartbeat?.cancel()
        val ref = connection ?: root.child("friendPresence/$me").child(UUID.randomUUID().toString())
        connection = ref
        heartbeat = scope.launch {
            try {
                ref.onDisconnect().removeValue().await()
                while (isActive && connection == ref) {
                    val value = if (state.enabled("quiet")) "quiet" else activity
                    ref.setValue(mapOf("state" to value,"at" to ServerValue.TIMESTAMP)).await()
                    delay(FriendPolicy.HEARTBEAT_MS)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status("Presence unavailable.") }
        }
    }

    private fun page(path: String, cursors: List<String>): Query {
        val query = root.child("$path/$me").orderByKey()
        return (cursors.lastOrNull()?.let { query.startAfter(it) } ?: query).limitToFirst(FriendPolicy.PAGE_SIZE+1)
    }

    fun turnPage(forward: Boolean, blocks: Boolean = false) {
        val cursors = if (blocks) blockPages else pages
        if (forward) {
            if (!(if (blocks) state.moreBlocks else state.nextPage)) return
            val last = if (blocks) state.blocked.lastOrNull() else edges.lastOrNull()?.other(me)
            cursors.add(last ?: return)
        } else if (cursors.isNotEmpty()) cursors.removeAt(cursors.lastIndex)
        detach(if (blocks) "blocks" else "links")
        syncPages()
    }

    fun refresh() {
        detach("links"); detach("blocks")
        subscriptions.keys.filter { it.startsWith("presence/") || it.startsWith("name/") }.forEach(::detach)
        syncPages()
    }

    private fun syncPages() {
        if (closed || me.isEmpty()) return
        syncInbox()
        if (!foreground || !roster) {
            detach("links"); detach("blocks")
            clearPeers()
            return
        }
        observe("blocks",page("friendBlocks",blockPages)) { data ->
            val ids = data.children.mapNotNull { it.key }.toList()
            publish(state.copy(blocked = ids.take(FriendPolicy.PAGE_SIZE).toSet(),
                moreBlocks = ids.size > FriendPolicy.PAGE_SIZE, previousBlocks = blockPages.isNotEmpty()))
        }
        observe("links",page("friendLinks",pages)) { data ->
            edges = data.children.take(FriendPolicy.PAGE_SIZE).mapNotNull {
                val from = it.child("sender").value as? String ?: return@mapNotNull null
                val to = it.child("recipient").value as? String ?: return@mapNotNull null
                val status = it.child("status").value as? String ?: return@mapNotNull null
                if (me !in listOf(from,to) || !FriendPolicy.canRequest(from,to)) return@mapNotNull null
                FriendRelationship(from,to,status,it.child("createdAt").asLong())
            }
            publish(state.copy(nextPage = data.childrenCount > FriendPolicy.PAGE_SIZE, previousPage = pages.isNotEmpty()))
            syncPeers()
        }
    }

    private fun syncPeers() {
        val ids = edges.map { it.other(me) }.toSet()
        val friends = edges.filter { it.status == "accepted" }.map { it.other(me) }.toSet()
        subscriptions.keys.filter { (it.startsWith("name/") && it.substringAfter('/') !in ids) ||
            (it.startsWith("presence/") && it.substringAfter('/') !in friends) }.forEach(::detach)
        names.keys.retainAll(ids)
        sessions.keys.retainAll(friends)
        render()
        for (id in ids) {
            observe("name/$id",root.child("friendProfiles/$id"),{ names.remove(id); render() }) {
                names[id] = ProfilePolicy.normalizeDisplayName(it.child("displayName").value as? String)
                render()
                updateAlerts()
            }
            if (id !in friends) continue
            observe("presence/$id",root.child("friendPresence/$id").orderByChild("at").limitToLast(5),{ sessions.remove(id); render() }) { data ->
                sessions[id] = data.children.map { (it.child("state").value as? String ?: "unknown") to it.child("at").asLong() }
                render()
            }
        }
    }

    private fun render() {
        val time = now()
        val entries = edges.map {
            val id = it.other(me)
            FriendEntry(it,names[id] ?: "Player", FriendPolicy.availability(sessions[id].orEmpty(),time,state.connected))
        }.sortedWith(compareBy<FriendEntry> { !it.available }.thenBy { !it.online }.thenBy { it.displayName })
        publish(state.copy(entries = entries))
        expiry?.cancel()
        val next = sessions.values.flatten().map { it.second + FriendPolicy.PRESENCE_TTL_MS + 1L }.filter { it > time }.minOrNull()
        if (next != null) expiry = scope.launch { delay(next-time); render() }
    }

    private fun clearPeers() {
        subscriptions.keys.filter { it.startsWith("name/") || it.startsWith("presence/") }.forEach(::detach)
        edges = emptyList()
        sessions.clear()
        names.clear()
        expiry?.cancel()
        publish(state.copy(entries = emptyList(),blocked = emptySet(),results = emptyList()))
    }

    private fun clear() {
        generation++
        scope.coroutineContext.cancelChildren()
        subscriptions.keys.toList().forEach(::detach)
        stopPresence()
        clearPeers()
        resetInbox()
        pages.clear(); blockPages.clear()
        revision = 0; offset = 0
        storedName = ""; preferencesLoaded = false; listed = null
    }

    fun close() {
        closed = true
        clear()
        scope.cancel()
    }

    private var inviteTimer: Job? = null
    private var pending = emptyList<FriendInvite>()
    private var summary = emptyList<FriendRelationship>()
    private val reviewed = mutableSetOf<String>()
    private val pendingRooms = mutableMapOf<String,Boolean>()
    private val inviteNames = mutableMapOf<String,String>()

    private fun resetInbox() {
        pending = emptyList()
        inviteTimer?.cancel()
        summary = emptyList()
        pendingRooms.clear()
        inviteNames.clear()
        reviewed.clear()
    }

    private fun syncInbox() {
        if (!menu || !foreground) {
            subscriptions.keys.filter { it == "inbox" || it == "activity" || it.startsWith("room/") }.forEach(::detach)
            inviteTimer?.cancel()
            pending = emptyList()
            summary = emptyList()
            pendingRooms.clear()
            publish(state.copy(invites = emptyList(),alert = ""))
            if (activity != "hosting") publish(state.copy(sent = emptyMap()))
            else updateAlerts()
            return
        }
        observe("activity",root.child("friendLinks/$me").orderByChild("updatedAt").limitToLast(FriendPolicy.PAGE_SIZE)) { data ->
            summary = data.children.mapNotNull { child ->
                val from = child.child("sender").value as? String ?: return@mapNotNull null
                val to = child.child("recipient").value as? String ?: return@mapNotNull null
                FriendRelationship(from,to,child.child("status").value as? String ?: "",child.child("createdAt").asLong())
            }
            updateAlerts()
        }
        observe("inbox",root.child("friendInvites/$me").orderByChild("createdAt").limitToLast(FriendPolicy.PAGE_SIZE)) { data ->
            pending = data.children.mapNotNull { item ->
                val sender = item.key ?: return@mapNotNull null
                val code = item.child("roomCode").value as? String ?: return@mapNotNull null
                val instance = item.child("instance").value as? String ?: return@mapNotNull null
                val at = item.child("createdAt").asLong()
                if (item.child("joined").value == true || !SessionSecurityPolicy.validRoomCode(code) ||
                    !FriendPolicy.fresh(at,now(),FriendPolicy.INVITE_TTL_MS)) return@mapNotNull null
                FriendInvite(sender,code,at,instance,names[sender] ?: inviteNames[sender] ?: "Friend")
            }
            val instances = pending.map { it.instance }.toSet()
            subscriptions.keys.filter { it.startsWith("room/") && it.substringAfter('/') !in instances }.forEach(::detach)
            pendingRooms.keys.retainAll(instances)
            pending.forEach { invite ->
                nameInviter(invite.sender)
                if (!FriendPolicy.protectedCode(invite.roomCode)) {
                    observe("room/"+invite.instance,root.child("rooms/"+invite.roomCode+"/status"),{
                        pendingRooms.remove(invite.instance); updateAlerts()
                    }) { status ->
                        pendingRooms[invite.instance] = status.exists()
                        updateAlerts()
                    }
                } else observe("room/"+invite.instance,root.child("friendRooms/"+invite.roomCode+"/meta"),{
                    pendingRooms.remove(invite.instance); updateAlerts()
                }) { meta ->
                    pendingRooms[invite.instance] = meta.child("instance").value == invite.instance &&
                        meta.child("host").value == invite.sender
                    updateAlerts()
                }
            }
            updateAlerts()
        }
        updateAlerts()
    }

    /** The friends list is not loaded on the home page, so the inviter's name is read on its own. */
    private fun nameInviter(sender: String) {
        if (sender in inviteNames) return
        inviteNames[sender] = names[sender] ?: "Friend"
        root.child("friendProfiles/$sender/displayName").get().addOnSuccessListener {
            if (closed || sender !in inviteNames) return@addOnSuccessListener
            inviteNames[sender] = ProfilePolicy.normalizeDisplayName(it.value as? String)
            updateAlerts()
        }
    }

    private fun updateAlerts() {
        if (closed || me.isEmpty()) return
        val time = now()
        val sent = state.sent.filterValues { FriendPolicy.fresh(it.createdAt,time,FriendPolicy.INVITE_TTL_MS) }
        pending = pending.filter { FriendPolicy.fresh(it.createdAt,time,FriendPolicy.INVITE_TTL_MS) }
        val current = pending.map { it.instance }.toSet()
        subscriptions.keys.filter { it.startsWith("room/") && it.substringAfter('/') !in current }.forEach(::detach)
        pendingRooms.keys.retainAll(current)
        val active = menu && foreground && state.connected
        val invites = if (!active || !state.enabled("invites") || state.enabled("quiet")) emptyList()
            else pending.filter { pendingRooms[it.instance] == true }.map { it.copy(displayName = names[it.sender] ?: inviteNames[it.sender] ?: it.displayName) }
        val events = mutableMapOf<String,String>()
        if (active && !state.enabled("quiet")) {
            if (state.enabled("inviteAlerts")) invites.forEach { events["${it.instance}:${it.createdAt}"] = "${it.displayName} invited you to play" }
            summary.forEach {
                val key = "${it.key}:${it.createdAt}:${it.status}"
                if (it.status == "pending" && it.recipient == me && state.enabled("requestAlerts")) events[key] = "Friend request"
                if (it.status == "accepted" && it.sender == me && state.enabled("acceptAlerts")) events[key] = "Friend request accepted"
            }
        }
        if (roster && reviewed.addAll(events.keys)) {
            while (reviewed.size > 128) reviewed.remove(reviewed.first())
            alertHistory?.edit { putString(me,reviewed.joinToString("|")) }
        }
        val unread = events.filterKeys { it !in reviewed }
        val message = when (unread.size) {
            0 -> ""
            1 -> unread.values.first() + " · View Friends"
            else -> "${unread.size} updates · View Friends"
        }
        val target = if (unread.isNotEmpty() && unread.values.all { it == "Friend request" }) "Requests" else "Friends"
        publish(state.copy(alert = message, alertTab = target, invites = invites, sent = sent))
        inviteTimer?.cancel()
        val expiry = (pending + sent.values).minOfOrNull { it.createdAt + FriendPolicy.INVITE_TTL_MS + 1 }
        if (expiry != null) inviteTimer = scope.launch { delay((expiry-time).coerceAtLeast(1)); updateAlerts() }
    }

    /** Ordinary rooms have no instance of their own. One value per room lets a recipient tell them apart. */
    private val openRooms = mutableMapOf<String,String>()

    fun invite(other: String, code: String) {
        if (!SessionSecurityPolicy.validRoomCode(code) || activity != "hosting" ||
            state.entries.none { it.relationship.other(me) == other && it.available && it.relationship.status == "accepted" })
            return status("That friend is not available right now.")
        command("Invite unavailable. Check the room and wait six seconds between invitations.") {
            val instance = if (FriendPolicy.protectedCode(code)) {
                val meta = root.child("friendRooms/$code/meta").get().await()
                check(meta.child("host").value == me)
                meta.child("instance").value as String
            } else openRooms.getOrPut(code) { UUID.randomUUID().toString() }
            check(activity == "hosting")
            val invite = mapOf("roomCode" to code,"createdAt" to ServerValue.TIMESTAMP,"instance" to instance)
            val path = "friendInvites/$other/$me"
            root.updateChildren(mapOf(path to invite,"friendInviteRate/$me" to mapOf("at" to ServerValue.TIMESTAMP,"peer" to other))).await()
            val at = root.child(path).get().await().child("createdAt").asLong()
            if (activity == "hosting") {
                publish(state.copy(sent = state.sent + (other to FriendInvite(me,code,at,instance))))
                updateAlerts()
            }
            "Game invitation sent."
        }
    }

    fun acceptInvite(invite: FriendInvite, onJoin: (String) -> Unit) {
        if (closed || !menu || !foreground || state.loading || !state.connected || invite !in state.invites ||
            !FriendPolicy.fresh(invite.createdAt, now(), FriendPolicy.INVITE_TTL_MS))
            return status("Invitation unavailable.")
        // The room manager atomically claims a private seat and consumes this exact invitation.
        // An ordinary room uses its code, so the invitation is finished here.
        if (!FriendPolicy.protectedCode(invite.roomCode)) root.child("friendInvites/$me/${invite.sender}").removeValue()
        onJoin(invite.roomCode)
    }

    fun cancelInvite(recipient: String) {
        val invite = state.sent[recipient] ?: return
        discard(recipient,invite)
    }

    fun dismissInvite(invite: FriendInvite) = discard(me,invite)

    private fun discard(recipient: String, invite: FriendInvite) {
        if (closed || !state.connected) return
        val epoch = generation
        val ref = root.child("friendInvites/$recipient/${invite.sender}")
        ref.runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.value != null && (data.child("instance").value != invite.instance ||
                    data.child("createdAt").value != invite.createdAt || data.child("joined").value == true))
                    return Transaction.abort()
                data.value = null
                return Transaction.success(data)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (closed || epoch != generation) return
                if (recipient != me) publish(state.copy(sent = state.sent - recipient))
                status(if (committed && error == null) "Invitation closed." else "Invitation changed or already accepted.")
            }
        },false)
    }
}
