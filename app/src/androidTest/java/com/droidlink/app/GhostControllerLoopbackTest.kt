package com.droidlink.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Single-device joiner->host controller loopback over real WebRTC DataChannels (local ICE, no
 * signaling backend, no capture). Joiner side uses the app's DigitalResyncState, DigitalResyncSender,
 * LatestAnalogUpdate and AnalogPulsePolicy. Host side applies the same digital rules as
 * MainActivity's host handler (per-stream sequence gate, held-button set, RESET clears all); it does
 * not drive uinput injection. Not a network-loss, latency or game test.
 */
@RunWith(AndroidJUnit4::class)
class GhostControllerLoopbackTest {
    private class HostModel {
        private val held = mutableSetOf<Int>()
        private val sequences = mutableMapOf<String, Long>()
        private var dpad = DpadState()
        private var lastTrigger = 0f
        var resets = 0; private set
        var triggerPresses = 0; private set
        var analogPackets = 0; private set

        @Synchronized fun apply(message: String) {
            val p = message.split('|')
            when (p.firstOrNull()) {
                "KEY" -> if (p.size >= 10 && accept("digital", p[4].toLong())) {
                    val key = p[8].toInt(); if (p[9] == "DOWN") held.add(key) else held.remove(key)
                }
                "DPAD" -> if (p.size >= 11 && accept("digital", p[4].toLong())) dpad = DpadState(p[8].toInt(), p[9].toInt())
                "RESET" -> { held.clear(); sequences.clear(); dpad = DpadState(); resets++ }
                "AXIS" -> if (accept("analog", p[1].toLong())) {
                    analogPackets++
                    val trigger = p[2].toFloat()
                    if (trigger >= .5f && lastTrigger < .5f) triggerPresses++
                    lastTrigger = trigger
                }
            }
        }
        private fun accept(stream: String, sequence: Long): Boolean {
            if (sequence <= (sequences[stream] ?: 0L)) return false
            sequences[stream] = sequence; return true
        }
        @Synchronized fun held() = held.toSet()
        @Synchronized fun dpad() = dpad
    }

    private class Loopback {
        val factory: PeerConnectionFactory
        val joiner: PeerConnection
        val host: PeerConnection
        val hostModel = AtomicReference(HostModel())
        private val queued = arrayOf(mutableListOf<IceCandidate>(), mutableListOf())
        private var ready = false
        private val connected = CountDownLatch(1)

        init {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(
                InstrumentationRegistry.getInstrumentation().targetContext).createInitializationOptions())
            Logging.enableLogToDebugOutput(Logging.Severity.LS_INFO)
            factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
            val peers = arrayOfNulls<PeerConnection>(2)
            fun observer(side: Int) = object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate) {
                    val target = synchronized(queued) { if (ready) peers[1 - side] else { queued[1 - side].add(candidate); null } }
                    target?.addIceCandidate(candidate)
                }
                override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                    if (side == 1 && state == PeerConnection.PeerConnectionState.CONNECTED) connected.countDown()
                }
                override fun onDataChannel(channel: DataChannel) {
                    if (side != 1) return
                    channel.registerObserver(object : DataChannel.Observer {
                        override fun onBufferedAmountChange(previous: Long) = Unit
                        override fun onStateChange() = Unit
                        override fun onMessage(buffer: DataChannel.Buffer) {
                            val bytes = ByteArray(buffer.data.remaining()); buffer.data.get(bytes)
                            hostModel.get().apply(String(bytes, Charsets.UTF_8))
                        }
                    })
                }
                override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
                override fun onIceConnectionReceivingChange(value: Boolean) = Unit
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
                override fun onIceCandidatesRemoved(values: Array<out IceCandidate>) = Unit
                override fun onAddStream(stream: MediaStream) = Unit
                override fun onRemoveStream(stream: MediaStream) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
            }
            for (i in 0..1) peers[i] = factory.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()), observer(i))!!
            joiner = peers[0]!!; host = peers[1]!!
        }

        /** Must be called once with the first channels already created, so the offer carries SCTP. */
        fun connect() {
            val offer = description(joiner, true)
            setDescription(joiner, offer, true); setDescription(host, offer, false)
            val answer = description(host, false)
            setDescription(host, answer, true); setDescription(joiner, answer, false)
            val pending = synchronized(queued) { ready = true; queued.map { it.toList() } }
            pending[0].forEach { joiner.addIceCandidate(it) }; pending[1].forEach { host.addIceCandidate(it) }
            assertTrue("Local ICE failed", connected.await(10, TimeUnit.SECONDS))
        }

        fun channel(label: String, ordered: Boolean, onState: (DataChannel.State) -> Unit = {}): DataChannel {
            val init = DataChannel.Init().apply { this.ordered = ordered; if (!ordered) maxRetransmits = 0 }
            val channel = joiner.createDataChannel(label, init)
            channel.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(previous: Long) = Unit
                override fun onMessage(buffer: DataChannel.Buffer) = Unit
                override fun onStateChange() = onState(channel.state())
            })
            if (channel.state() == DataChannel.State.OPEN) onState(DataChannel.State.OPEN)  // same hardening as WebRtcManager
            return channel
        }

        fun dispose() { joiner.dispose(); host.dispose(); factory.dispose() }
    }

    private fun send(channel: DataChannel?, message: String): Boolean =
        channel?.state() == DataChannel.State.OPEN &&
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(message.toByteArray(Charsets.UTF_8)), false))

    private fun waitFor(what: String, timeoutMs: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for $what")
            Thread.sleep(5)
        }
    }

    @Test fun releaseLostWhileControlChannelDownIsRepairedOnReopen() {
        val loop = Loopback()
        val state = DigitalResyncState()
        var sequence = 0L
        val current = AtomicReference<DataChannel?>()
        val sender = DigitalResyncSender(state, { send(current.get(), it) }, { ++sequence }, { System.currentTimeMillis() })
        val header = DigitalResyncSender.Header("ghost-loop", "device-1", 2, 0L)
        var dpad = DpadState()
        val opened = AtomicReference(CountDownLatch(1))
        val closed = CountDownLatch(1)
        // Same glue as MainActivity: WebRTC callbacks hop to one app thread before touching state or sending.
        val glue = java.util.concurrent.Executors.newSingleThreadExecutor()
        fun onState(value: DataChannel.State) = try { glue.execute {
            Log.i("GhostLoopback", "JOINER_CONTROL_CHANNEL_STATE: $value")
            if (value == DataChannel.State.OPEN) { if (state.channelOpened()) sender.resync(header, dpad, "control channel reopened"); opened.get().countDown() }
            else if (value == DataChannel.State.CLOSING || value == DataChannel.State.CLOSED) { state.channelClosed(); if (value == DataChannel.State.CLOSED) closed.countDown() }
        } } catch (_: java.util.concurrent.RejectedExecutionException) { Unit }
        fun key(code: Int, down: Boolean) {
            state.key(code, down)
            if (!send(current.get(), "KEY|ghost-loop|device-1|2|${++sequence}|0|0|0|$code|${if (down) "DOWN" else "UP"}")) state.sendFailed()
        }
        fun dpadTo(next: DpadState) {
            dpad = next
            if (!send(current.get(), "DPAD|ghost-loop|device-1|2|${++sequence}|0|0|0|${next.x}|${next.y}|KEY")) state.sendFailed()
        }
        try {
            current.set(loop.channel("droidlink-controls", true, ::onState))
            // As in the app, the unordered axis channel stays open while the control channel recovers.
            val axis = loop.channel("droidlink-axes", false)
            loop.connect()
            waitFor("axis channel open", 5_000) { axis.state() == DataChannel.State.OPEN }
            assertTrue(opened.get().await(5, TimeUnit.SECONDS))
            val model = loop.hostModel.get()

            key(96, true)                                   // A down, delivered
            waitFor("host to hold A") { model.held() == setOf(96) }

            current.get()!!.close()                         // control channel drops
            assertTrue(closed.await(5, TimeUnit.SECONDS))
            key(96, false)                                  // A released while down: lost
            key(97, true)                                   // B pressed while down: lost
            dpadTo(DpadState(1, 0))                         // D-pad right while down: lost
            assertTrue(state.pending)
            Thread.sleep(200)
            assertEquals("Precondition: without resync the host keeps A stuck", setOf(96), model.held())

            opened.set(CountDownLatch(1))
            current.set(loop.channel("droidlink-controls", true, ::onState))  // channel recovered
            val reopened = opened.get().await(5, TimeUnit.SECONDS)
            Log.i("GhostLoopback", "RECOVERY_CHANNEL id=${current.get()!!.id()} state=${current.get()!!.state()} axis=${axis.state()} peer=${loop.joiner.connectionState()} opened=$reopened")
            assertTrue("Recovered control channel did not open", reopened)
            waitFor("resync to reach host") { model.resets == 1 && model.held() == setOf(97) && model.dpad() == DpadState(1, 0) }
            assertFalse("A must not stay stuck", 96 in model.held())
            assertFalse(state.pending)

            key(97, false); dpadTo(DpadState())             // normal input continues after resync
            waitFor("host to return to neutral") { model.held().isEmpty() && model.dpad() == DpadState() }
            Log.i("GhostLoopback", "DIGITAL_RESYNC_LOOPBACK passed: stuckBeforeResync=[96] heldAfterResync=[97] dpadAfterResync=RIGHT resets=${model.resets} scope=single-device-local-DataChannel excludes=uinput+network-loss+game")
        } finally { glue.shutdown(); current.get()?.close(); loop.dispose() }
    }

    @Test fun fastTriggerTapsSurviveAnalogLimiterOverRealAxisChannel() {
        val loop = Loopback()
        val axisOpen = CountDownLatch(1)
        val axis = loop.channel("droidlink-axes", false) { if (it == DataChannel.State.OPEN) axisOpen.countDown() }
        try {
            loop.connect()
            assertTrue(axisOpen.await(5, TimeUnit.SECONDS))
            val taps = 40
            fun simulate(policy: Boolean): Pair<Int, HostModel> {
                val model = HostModel(); loop.hostModel.set(model)
                var now = 0L; var sequence = 0L; var sentPresses = 0; var lastSent = 0f
                val tasks = mutableListOf<Pair<Long, Runnable>>()
                val limiter = LatestAnalogUpdate(ControllerTransportPolicy.ANALOG_SEND_INTERVAL_MS, { now },
                    { r, delay -> tasks += (now + delay) to r }, { r -> tasks.removeAll { it.second === r } }) { values, _ ->
                    if (values[5] >= .5f && lastSent < .5f) sentPresses++
                    lastSent = values[5]
                    assertTrue(send(axis, "AXIS|${++sequence}|${values[5]}"))
                }
                if (policy) limiter.deliverBeforeReplace = AnalogPulsePolicy::wouldEraseTriggerPeak
                // Stick moves every 4 ms (continuous play). Each tap: trigger pressed at 40k+1 ms, released 3 ms later.
                for (t in 0L..(taps * 40L + 40L)) {
                    now = t
                    tasks.filter { it.first <= t }.forEach { task -> tasks.remove(task); task.second.run() }
                    val pressed = t < taps * 40L && t % 40L in 1L..3L
                    if (t % 4L == 0L || t % 40L == 1L) {
                        limiter.offer(floatArrayOf((t % 100) / 100f, 0f, 0f, 0f, 0f, if (pressed) 1f else 0f, 0f, 0f), t)
                    }
                    if (t % 50L == 0L) Thread.sleep(1)  // let SCTP drain without changing the synthetic clock
                }
                val sent = sequence
                waitFor("axis packets at host") { model.analogPackets >= sent * 9 / 10 }
                Thread.sleep(100)
                return sentPresses to model
            }
            val (withoutSent, _) = simulate(policy = false)
            val (withSent, withHost) = simulate(policy = true)
            assertEquals("Precondition: plain limiter coalesces every tap away", 0, withoutSent)
            assertEquals("Every tap press must leave the joiner", taps, withSent)
            assertEquals("Every tap press must reach the host over the real axis channel", taps, withHost.triggerPresses)
            Log.i("GhostLoopback", "TRIGGER_TAP_LOOPBACK taps=$taps pressesSentWithoutPolicy=$withoutSent pressesSentWithPolicy=$withSent hostPressesWithPolicy=${withHost.triggerPresses} hostAxisPackets=${withHost.analogPackets} scope=single-device-local-unordered-DataChannel excludes=packet-loss+uinput+game")
        } finally { axis.close(); loop.dispose() }
    }

    private companion object {
        fun description(peer: PeerConnection, offer: Boolean): SessionDescription {
            val done = CountDownLatch(1)
            var result: SessionDescription? = null
            val observer = object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription) { result = value; done.countDown() }
                override fun onCreateFailure(error: String) { done.countDown() }
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String) = Unit
            }
            if (offer) peer.createOffer(observer, MediaConstraints()) else peer.createAnswer(observer, MediaConstraints())
            assertTrue(done.await(5, TimeUnit.SECONDS)); return requireNotNull(result)
        }

        fun setDescription(peer: PeerConnection, value: SessionDescription, local: Boolean) {
            val done = CountDownLatch(1)
            var failure: String? = null
            val observer = object : SdpObserver {
                override fun onSetSuccess() { done.countDown() }
                override fun onSetFailure(error: String) { failure = error; done.countDown() }
                override fun onCreateSuccess(value: SessionDescription) = Unit
                override fun onCreateFailure(error: String) = Unit
            }
            if (local) peer.setLocalDescription(observer, value) else peer.setRemoteDescription(observer, value)
            assertTrue(done.await(5, TimeUnit.SECONDS)); assertNull(failure, failure)
        }
    }
}
