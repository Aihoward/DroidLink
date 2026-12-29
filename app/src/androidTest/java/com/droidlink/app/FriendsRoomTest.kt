package com.droidlink.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Real SDKs with two isolated users. Synthetic signaling only, no TURN, capture or peers. */
@RunWith(AndroidJUnit4::class)
class FriendsRoomTest {
    private suspend fun eventually(label: String, check: () -> Boolean) {
        val started = android.os.SystemClock.elapsedRealtime()
        // A server can need up to a minute to notice a lost socket.
        repeat(900) {
            if (check()) {
                android.util.Log.d("DroidLink", "TEST_WAIT: $label ms=${android.os.SystemClock.elapsedRealtime() - started}")
                return
            }
            delay(80)
        }
        error("Timed out waiting for $label")
    }

    /** Records what the other side of the room sees while one SDK loses its connection. */
    private class Watch(private val ref: DatabaseReference) : ValueEventListener {
        val seen = mutableListOf<String?>()
        init { ref.addValueEventListener(this) }
        override fun onDataChange(snapshot: DataSnapshot) { seen += snapshot.value?.toString() }
        override fun onCancelled(error: DatabaseError) = Unit
        fun droppedAndReturned() = seen.lastOrNull() != null && seen.dropWhile { it == null }.contains(null)
        fun close() = ref.removeEventListener(this)
    }

    @Test fun guestSeatReturnsAfterADroppedConnection() = runBlocking {
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val app = FirebaseApp.initializeApp(context,FirebaseApp.getInstance().options,"observer-"+UUID.randomUUID())
            val observer = FirebaseDatabase.getInstance(app).apply { useEmulator("127.0.0.1",9000) }
            val manager = FirebaseRoomManager()
            val metadata = MultiplayerParticipantMetadata("4.1",1,"Guest")
            val created = CompletableDeferred<String>()
            manager.createRoom(metadata,{created.complete(it)},{created.completeExceptionally(Exception(it))})
            val code = withTimeout(8_000) { created.await() }
            val watch = Watch(observer.getReference("rooms/$code/claims/2/joinerId"))
            try {
                val joined = CompletableDeferred<RemoteSlotAssignment>()
                val joiner = UUID.randomUUID().toString()
                manager.claimRemoteSlot(code,joiner,metadata,{joined.complete(it)},{joined.completeExceptionally(Exception(it))})
                val seat = withTimeout(8_000) { joined.await() }
                eventually("claim visible") { watch.seen.lastOrNull() == joiner }
                // Drop within milliseconds of joining, before the keeper has received any event. The server
                // may or may not notice so short a session. Either way the player must hold the seat after.
                manager.keepClaim(code,seat,metadata)
                DroidLinkFirebase.database.goOffline()
                delay(300)
                DroidLinkFirebase.database.goOnline()
                delay(6_000)
                assertEquals("Seat after an immediate drop",joiner,watch.seen.last())
                repeat(6) { round ->
                    watch.seen.clear()
                    DroidLinkFirebase.database.goOffline()
                    eventually("claim dropped $round") { null in watch.seen }
                    DroidLinkFirebase.database.goOnline()
                    eventually("claim restored $round") { watch.seen.lastOrNull() == joiner }
                    // Give the server time to register the next cleanup, so the next drop is visible.
                    delay(1_000)
                }
                // Rapid drops can land before that cleanup exists. The seat may then never disappear,
                // but the player must hold it afterwards and it must still be released by a later drop.
                repeat(20) {
                    DroidLinkFirebase.database.goOffline()
                    delay(20L + it * 7)
                    DroidLinkFirebase.database.goOnline()
                    delay(40L + it * 13)
                }
                delay(500)
                eventually("seat after rapid drops") { watch.seen.last() == joiner }
                delay(6_000)
                assertEquals("Seat stays after rapid drops",joiner,watch.seen.last())
                watch.seen.clear()
                DroidLinkFirebase.database.goOffline()
                eventually("cleanup still registered") { null in watch.seen }
                DroidLinkFirebase.database.goOnline()
                eventually("final restore") { watch.seen.lastOrNull() == joiner }
                manager.releaseRemoteSlot(code,seat)
                eventually("deliberate leave") { watch.seen.last() == null }
                delay(1_500)
                assertNull("A player who left must not reappear",watch.seen.last())
            } finally {
                DroidLinkFirebase.database.goOnline()
                watch.close()
                manager.deleteRoom(code)
                app.delete()
            }
        }
    }

    /** A room with a host and three players, each on their own connection. */
    private suspend fun threePlayers(test: suspend (code: String, host: FirebaseRoomManager, players: List<Pair<FirebaseRoomManager,FirebaseDatabase>>, seat: Watch) -> Unit) =
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val apps = List(3) { FirebaseApp.initializeApp(context,FirebaseApp.getInstance().options,"player-$it-"+UUID.randomUUID()) }
            val players = apps.map { app ->
                val database = FirebaseDatabase.getInstance(app).apply { useEmulator("127.0.0.1",9000) }
                FirebaseRoomManager(database) to database
            }
            val host = FirebaseRoomManager()
            val created = CompletableDeferred<String>()
            host.createRoom(guest,{created.complete(it)},{created.completeExceptionally(Exception(it))})
            val code = withTimeout(8_000) { created.await() }
            val seat = Watch(DroidLinkFirebase.database.getReference("rooms/$code/claims/2"))
            try { test(code,host,players,seat) } finally {
                players.forEach { it.second.goOnline() }
                seat.close()
                host.stopListening()
                host.deleteRoom(code)
                apps.forEach { it.delete() }
            }
        }

    private val guest = MultiplayerParticipantMetadata("4.1",1,"Guest")

    private suspend fun FirebaseRoomManager.join(code: String, previous: RemoteSlotAssignment? = null): RemoteSlotAssignment {
        val next = CompletableDeferred<RemoteSlotAssignment>()
        claimRemoteSlot(code,UUID.randomUUID().toString(),guest,{next.complete(it)},{next.completeExceptionally(Exception(it))},previous=previous)
        return withTimeout(8_000) { next.await() }
    }

    /**
     * The first player's signaling drops while the host still has their working connection, and others join in
     * that moment, before the host could react.
     */
    @Test fun aNewPlayerNeverSharesTheSeatOfOneWhoIsStillPlaying() = runBlocking {
        threePlayers { code, _, players, seat ->
            val one = players[0].first.join(code)
            assertEquals(2,one.playerSlot)
            // What a connected player leaves in the room.
            DroidLinkFirebase.database.getReference("rooms/$code/slots/2/answer").setValue("v=0").await()
            eventually("first player seated") { seat.seen.lastOrNull() != null }
            players[0].second.goOffline()
            eventually("first player's claim dropped") { null in seat.seen.dropWhile { it == null } }
            assertEquals("Second player",3,players[1].first.join(code).playerSlot)
            assertEquals("Third player",4,players[2].first.join(code).playerSlot)
        }
    }

    /** The host puts the claim back, which also protects the seat from players on older versions. */
    @Test fun theHostHoldsASeatUntilItsPlayerReturns() = runBlocking {
        threePlayers { code, host, players, seat ->
            val claims = mutableListOf<RemoteParticipantClaim>()
            var stillConnected = true // The app holds a seat only while the player's peer is alive.
            host.listenForRemoteClaims(code,"test",{ claims += it },{ if (stillConnected && !it.held) host.holdSeat(code,it,guest) },{ error(it) })
            val one = players[0].first.join(code)
            players[0].first.keepClaim(code,one,guest)
            eventually("first player seated") { claims.any { it.joinerId == one.joinerId } }
            delay(1_000)
            players[0].second.goOffline()
            eventually("seat held") { claims.last().held }
            assertEquals(one.joinerId,claims.last().joinerId)
            assertEquals("Second player",3,players[1].first.join(code).playerSlot)
            players[0].second.goOnline()
            eventually("first player back in the same seat") { claims.last { it.playerSlot == 2 }.let { !it.held && it.joinerId == one.joinerId } }
            assertEquals("Third player",4,players[2].first.join(code).playerSlot)

            // The connection is rebuilt under a new session while the host still holds the old one.
            players[0].second.goOffline()
            eventually("held again") { claims.last { it.playerSlot == 2 }.held }
            players[0].second.goOnline()
            val back = players[0].first.join(code,previous=one)
            assertEquals("Same number after a rebuild",2,back.playerSlot)
            assertNotEquals(one.joinerId,back.joinerId)

            // A held seat is given back only for the player it was held for.
            host.releaseHeldSeat(code,2,one.joinerId)
            delay(1_500)
            assertNotNull("The returned player keeps the seat",seat.seen.last())
            stillConnected = false
            host.releaseHeldSeat(code,2,back.joinerId)
            eventually("seat free") { seat.seen.last() == null }
        }
    }

    @Test fun connectingFriendsWorksRightAfterUsingRoomCodes() = runBlocking {
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            repeat(12) { round ->
                FirebaseAuth.getInstance().signOut()
                // Keeps a signed-out connection open, as room-code play does.
                val guest = Watch(DroidLinkFirebase.database.getReference("rooms/123456/status"))
                eventually("signed-out connection $round") { guest.seen.isNotEmpty() }
                var state = FriendState()
                val friends = FriendsRepository { state = it }
                try {
                    friends.start("Player $round")
                    eventually("first answer $round") { !state.loading && (state.id.isNotEmpty() || state.status.isNotEmpty()) }
                    assertTrue("Round $round: ${state.status}",state.id.isNotEmpty())
                } finally {
                    friends.close()
                    guest.close()
                }
            }
            FirebaseAuth.getInstance().signOut()
        }
    }

    @Test fun manualGuestCodeSupportsThreeRemotePlayers() = runBlocking {
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            val manager = FirebaseRoomManager()
            val metadata = MultiplayerParticipantMetadata("4.1",1,"Guest")
            val created = CompletableDeferred<String>()
            manager.createRoom(metadata,{created.complete(it)},{created.completeExceptionally(Exception(it))})
            val code = withTimeout(8_000) { created.await() }
            try {
                assertFalse(FriendPolicy.protectedCode(code))
                suspend fun join(): RemoteSlotAssignment {
                    val next = CompletableDeferred<RemoteSlotAssignment>()
                    manager.claimRemoteSlot(code,UUID.randomUUID().toString(),metadata,
                        {next.complete(it)},{next.completeExceptionally(IllegalStateException(it))})
                    return withTimeout(8_000) { next.await() }
                }
                val players = List(3) { join() }
                assertEquals(listOf(2,3,4),players.map { it.playerSlot })
                val full = runCatching { join() }.exceptionOrNull()
                assertTrue(full?.message.orEmpty().contains("full"))
                manager.releaseRemoteSlot(code,players[1])
                val claim = DroidLinkFirebase.database.getReference("rooms/$code/claims/3")
                withTimeout(8_000) { while (claim.get().await().exists()) delay(100) }
                val replacement = join()
                assertEquals(3,replacement.playerSlot)
                manager.releaseRemoteSlot(code,players[1])
                // Let the stale transaction finish before checking the current occupant.
                DroidLinkFirebase.database.getReference("rooms/$code/status").setValue("connected").await()
                assertEquals(replacement.joinerId, claim.child("joinerId").get().await().value)
            } finally {
                manager.deleteRoom(code)
            }
        }
    }

    @Test fun twoUsersJoinAndRelease() = runBlocking {
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val app = FirebaseApp.initializeApp(context,FirebaseApp.getInstance().options,"guest-"+UUID.randomUUID())
            val auth = FirebaseAuth.getInstance(app).apply { useEmulator("127.0.0.1",9099) }
            val database = FirebaseDatabase.getInstance(app).apply { useEmulator("127.0.0.1",9000) }
            var host = FriendState()
            var guest = FriendState()
            val a = FriendsRepository { host = it }
            val b = FriendsRepository({auth},{database}) { guest = it }
            val manager = FirebaseRoomManager()
            val admission = FriendRoomAdmission(database.reference,auth)
            var code = ""
            try {
                a.surface(true,true,"online")
                b.surface(true,true,"online")
                a.start("Host")
                b.start("Visitor")
                eventually("two online profiles") { host.connected && guest.connected && !host.loading && !guest.loading }
                assertNotEquals(host.id,guest.id)
                b.search(host.id)
                eventually("exact lookup") { guest.results.singleOrNull()?.id == host.id && !guest.loading }
                b.addFriend(host.id)
                eventually("request") { host.entries.any { it.relationship.sender == guest.id } && !guest.loading }
                a.accept(host.entries.single { it.relationship.sender == guest.id }.relationship)
                eventually("available friend") { !host.loading && host.entries.any { it.available } }
                // Disconnect only the isolated visitor SDK. The host remains connected.
                database.goOffline()
                eventually("offline presence") { !guest.connected && host.entries.none { it.online } }
                database.goOnline()
                eventually("reconnected guest") { guest.connected && host.entries.any { it.available } }
                val metadata = MultiplayerParticipantMetadata("4.1",1,"Host")
                val created = CompletableDeferred<String>()
                manager.createRoom(metadata,{created.complete(it)},{created.completeExceptionally(Exception(it))},true)
                code = withTimeout(8_000) { created.await() }
                assertTrue(FriendPolicy.protectedCode(code))
                val ready = CompletableDeferred<Unit>()
                manager.saveOffer(code,2,"v=0\r\na=fingerprint:synthetic\r\nm=video 9\r\n",
                    {ready.complete(Unit)},{ready.completeExceptionally(Exception(it))})
                withTimeout(8_000) { ready.await() }
                a.surface(false,true,"hosting")
                a.invite(guest.id,code)
                b.surface(false,false,"busy")
                eventually("send confirmation") { !host.loading }
                assertTrue("Send failed: ${host.status}",host.sent.isNotEmpty())
                assertTrue(guest.invites.isEmpty())
                assertTrue(guest.alert.isEmpty())
                b.surface(true,false,"online")
                eventually("idle invite") { guest.invites.isNotEmpty() && guest.alert.isNotEmpty() }
                val invite = guest.invites.single()
                val joined = CompletableDeferred<RemoteSlotAssignment>()
                b.acceptInvite(invite) {
                    admission.claim(it,UUID.randomUUID().toString(),metadata.copy(displayName="Visitor"),invite,false,
                        { slot -> joined.complete(slot) },{ reason -> joined.completeExceptionally(Exception(reason)) })
                }
                val assignment = withTimeout(8_000) { joined.await() }
                assertEquals(2,assignment.playerSlot)
                val claims = DroidLinkFirebase.database.getReference("friendRooms/$code/claims")
                assertEquals(guest.id,claims.child("2/uid").get().await().value)
                // The player drops and returns to the same seat with the same session.
                admission.keep(code,assignment,metadata.copy(displayName="Visitor"))
                val seat = Watch(claims.child("2/joinerId"))
                eventually("private claim visible") { seat.seen.lastOrNull() == assignment.joinerId }
                database.goOffline()
                eventually("private claim dropped") { seat.seen.last() == null }
                database.goOnline()
                eventually("private claim restored") { seat.seen.last() == assignment.joinerId }
                // The host drops. The room and its player survive, and admission reopens.
                val live = Watch(database.getReference("friendRooms/$code/claims/2/joinerId"))
                DroidLinkFirebase.database.goOffline()
                delay(1_500)
                assertEquals(assignment.joinerId,live.seen.last())
                DroidLinkFirebase.database.goOnline()
                // The recovery below succeeds only after the host has reopened admission.
                live.close()
                seat.close()
                admission.release(code,assignment,recovery = true)
                withTimeout(8_000) {
                    while (claims.child("2").get().await().exists()) delay(100)
                }
                val recovered = CompletableDeferred<RemoteSlotAssignment>()
                admission.claim(code,UUID.randomUUID().toString(),metadata.copy(displayName="Visitor"),null,true,
                    { recovered.complete(it) },{ reason -> recovered.completeExceptionally(Exception(reason)) })
                val replacement = withTimeout(20_000) { recovered.await() }
                assertNotEquals(assignment.joinerId,replacement.joinerId)
                assertEquals(2,replacement.playerSlot)
                admission.release(code,replacement)
                withTimeout(8_000) {
                    while (claims.child("2").get().await().exists()) delay(100)
                }
                withTimeout(8_000) {
                    val seat = database.getReference("friendSeats/${guest.id}")
                    while (seat.get().await().exists()) delay(100)
                }
                eventually("invite consumed") { guest.invites.isEmpty() }
            } finally {
                if (code.isNotEmpty()) manager.deleteRoom(code)
                a.close()
                FirebaseAuth.getInstance().signOut()
                b.close()
                auth.signOut()
                app.delete()
            }
        }
    }

    /** What the owner asked for: type a name, add that player, and invite them to a room with a normal code. */
    @Test fun findByNameThenInviteToAnOrdinaryRoom() = runBlocking {
        withContext(Dispatchers.Main) {
            check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val app = FirebaseApp.initializeApp(context,FirebaseApp.getInstance().options,"named-"+UUID.randomUUID())
            val auth = FirebaseAuth.getInstance(app).apply { useEmulator("127.0.0.1",9099) }
            val database = FirebaseDatabase.getInstance(app).apply { useEmulator("127.0.0.1",9000) }
            FirebaseAuth.getInstance().signOut()
            val tag = UUID.randomUUID().toString().take(6)
            var host = FriendState()
            var guest = FriendState()
            val a = FriendsRepository { host = it }
            val b = FriendsRepository({auth},{database}) { guest = it }
            val manager = FirebaseRoomManager()
            var code = ""
            try {
                a.surface(true,true,"online"); b.surface(true,true,"online")
                a.start("Cam $tag"); b.start("Visitor $tag")
                eventually("two profiles") { host.connected && guest.connected && !host.loading && !guest.loading }
                val listing = database.getReference("friendDirectory/${guest.id}")
                withTimeout(10_000) { while (!listing.get().await().exists()) delay(100) }

                a.search("  VISITOR ${tag.take(3)}")
                eventually("found by name") { !host.loading && (host.results.isNotEmpty() || host.status.isNotEmpty()) }
                assertEquals("Name search: ${host.status}",listOf(guest.id),host.results.map { it.id })
                assertEquals("Visitor $tag",host.results.single().name)
                a.addFriend(guest.id)
                eventually("request") { guest.entries.any { it.relationship.sender == host.id } && !host.loading }
                b.accept(guest.entries.single { it.relationship.sender == host.id }.relationship)
                eventually("available friend") { !guest.loading && host.entries.any { it.available } }

                val created = CompletableDeferred<String>()
                manager.createRoom(MultiplayerParticipantMetadata("4.1",1,"Host"),{created.complete(it)},{created.completeExceptionally(Exception(it))})
                code = withTimeout(8_000) { created.await() }
                assertFalse(FriendPolicy.protectedCode(code))
                a.surface(false,true,"hosting")
                b.surface(true,false,"online")
                a.invite(guest.id,code)
                eventually("invitation sent") { !host.loading }
                assertTrue("Send failed: ${host.status}",host.sent.isNotEmpty())
                eventually("invitation with the host's name") { guest.alert.startsWith("Cam $tag invited you to play") }
                var joinCode = ""
                b.acceptInvite(guest.invites.single()) { joinCode = it }
                assertEquals(code,joinCode)
                eventually("invitation finished") { guest.invites.isEmpty() }

                // Turning the setting off removes the player from name search.
                b.preference("search",false)
                withTimeout(10_000) { while (listing.get().await().exists()) delay(100) }
            } finally {
                if (code.isNotEmpty()) manager.deleteRoom(code)
                a.close(); FirebaseAuth.getInstance().signOut()
                b.close(); auth.signOut()
                app.delete()
            }
        }
    }
}
