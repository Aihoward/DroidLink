package com.droidlink.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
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
        repeat(150) {
            if (check()) return
            delay(80)
        }
        error("Timed out waiting for $label")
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
                eventually("exact lookup") { guest.result?.id == host.id && !guest.loading }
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
                admission.release(code,assignment,recovery = true)
                withTimeout(8_000) {
                    while (claims.child("2").get().await().exists()) delay(100)
                }
                val recovered = CompletableDeferred<RemoteSlotAssignment>()
                admission.claim(code,UUID.randomUUID().toString(),metadata.copy(displayName="Visitor"),null,true,
                    { recovered.complete(it) },{ reason -> recovered.completeExceptionally(Exception(reason)) })
                val replacement = withTimeout(8_000) { recovered.await() }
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
}
