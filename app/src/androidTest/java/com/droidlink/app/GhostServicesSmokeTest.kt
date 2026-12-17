package com.droidlink.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Opt-in live-service smoke test for the Ghost package (run with instrumentation arg ghostServices=1).
 * Touches the production signaling database and TURN worker: creates one temporary room and deletes it,
 * and requests one set of TURN credentials. Logs counts and outcomes only, never credentials or SDP.
 */
@RunWith(AndroidJUnit4::class)
class GhostServicesSmokeTest {
    @Before fun optIn() {
        assumeTrue("Live-service smoke test is opt-in", InstrumentationRegistry.getArguments().getString("ghostServices") == "1")
    }

    @Test fun turnCredentialsYieldRelayCandidate() {
        val result = AtomicReference<Result<List<PeerConnection.IceServer>>?>()
        val fetched = CountDownLatch(1)
        TurnServerManager.fetchIceServers { result.set(it); fetched.countDown() }
        assertTrue("TURN worker did not answer", fetched.await(30, TimeUnit.SECONDS))
        val servers = result.get()!!.getOrElse { fail("TURN fetch failed: ${it.javaClass.simpleName}"); return }
        assertTrue("TURN worker returned no ICE servers", servers.isNotEmpty())

        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(
            InstrumentationRegistry.getInstrumentation().targetContext).createInitializationOptions())
        val factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
        val relay = AtomicInteger(); val total = AtomicInteger()
        val gotRelay = CountDownLatch(1)
        val config = PeerConnection.RTCConfiguration(servers).apply { iceTransportsType = PeerConnection.IceTransportsType.RELAY }
        val peer = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                total.incrementAndGet()
                if (candidate.sdp.contains(" typ relay")) { relay.incrementAndGet(); gotRelay.countDown() }
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(value: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(values: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
        })!!
        try {
            peer.createDataChannel("ghost-smoke", DataChannel.Init())
            val offer = AtomicReference<SessionDescription?>()
            val created = CountDownLatch(1)
            peer.createOffer(object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription) { offer.set(value); created.countDown() }
                override fun onCreateFailure(error: String) { created.countDown() }
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String) = Unit
            }, MediaConstraints())
            assertTrue(created.await(5, TimeUnit.SECONDS)); assertNotNull(offer.get())
            peer.setLocalDescription(object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription) = Unit
                override fun onCreateFailure(error: String) = Unit
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String) = Unit
            }, offer.get())
            assertTrue("No TURN relay candidate gathered", gotRelay.await(20, TimeUnit.SECONDS))
            Log.i("GhostSmoke", "TURN_SMOKE ok iceServers=${servers.size} relayCandidates=${relay.get()} candidates=${total.get()}")
        } finally { peer.dispose(); factory.dispose() }
    }

    @Test fun signalingRoomCanBeCreatedAndDeletedByGhostPackage() {
        val firebase = FirebaseRoomManager()
        val code = AtomicReference<String?>(); val error = AtomicReference<String?>()
        val done = CountDownLatch(1)
        val metadata = MultiplayerParticipantMetadata(BuildConfig.VERSION_NAME, MultiplayerCompatibility.PROTOCOL_VERSION, "Ghost Smoke")
        firebase.createRoom(metadata, { code.set(it); done.countDown() }, { error.set(it); done.countDown() })
        assertTrue("Firebase did not answer", done.await(30, TimeUnit.SECONDS))
        assertNull("Room create failed: ${error.get()}", error.get())
        val room = code.get()!!
        try {
            val firstObservedName = AtomicReference<String?>()
            val firstClaimObserved = CountDownLatch(1)
            val renamedClaimObserved = CountDownLatch(1)
            firebase.listenForRemoteClaims(room, "ghost-profile-smoke", { claim ->
                firstObservedName.compareAndSet(null, claim.displayName)
                firstClaimObserved.countDown()
                if (claim.displayName == "Ghost Renamed") renamedClaimObserved.countDown()
            }, {}, { error.set(it) })
            // Joining our own room exercises the read path and version gate without a second device.
            val claimed = CountDownLatch(1); val claimError = AtomicReference<String?>()
            val assignment = AtomicReference<RemoteSlotAssignment?>()
            firebase.claimRemoteSlot(room, "ghost-smoke-joiner", metadata, { assignment.set(it); claimed.countDown() }, { claimError.set(it); claimed.countDown() })
            assertTrue("Slot claim did not answer", claimed.await(30, TimeUnit.SECONDS))
            assertNull("Slot claim failed: ${claimError.get()}", claimError.get())
            assertTrue("Host did not observe the claim", firstClaimObserved.await(10, TimeUnit.SECONDS))
            assertEquals("Name must arrive with the initial claim", metadata.displayName, firstObservedName.get())
            val reclaimed = CountDownLatch(1)
            val retained = AtomicReference<RemoteSlotAssignment?>()
            firebase.claimRemoteSlot(room, "ghost-smoke-joiner", metadata.copy(displayName = "Ghost Renamed"), {
                retained.set(it); reclaimed.countDown()
            }, { claimError.set(it); reclaimed.countDown() })
            assertTrue("Slot reclaim did not answer", reclaimed.await(10, TimeUnit.SECONDS))
            assertNull(claimError.get())
            assertEquals("Profile changes must retain the player slot", assignment.get(), retained.get())
            assertTrue("Host did not observe the new name", renamedClaimObserved.await(10, TimeUnit.SECONDS))
            assignment.get()?.let { firebase.releaseRemoteSlot(room, it) }
            Log.i("GhostSmoke", "FIREBASE_SMOKE ok create=true claim=true slot=P${assignment.get()?.playerSlot} package=${BuildConfig.APPLICATION_ID}")
        } finally {
            firebase.stopListening()
            firebase.deleteRoom(room)
            Thread.sleep(2_000)
        }
    }
}
