package com.droidlink.app

import org.junit.Assert.*
import org.junit.Test

class VoiceChatPolicyTest {
    private val sdp = "v=0\r\na=fingerprint:sha-256 AA\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=1\r\n"

    /** Runs scheduled steps in order without waiting. */
    private class Clock {
        var now = 0L
        private val queue = mutableListOf<Pair<Long, () -> Unit>>()
        fun later(delay: Long, action: () -> Unit) { queue += now + delay to action }
        fun advance(ms: Long) {
            val end = now + ms
            while (true) { val next = queue.filter { it.first <= end }.minByOrNull { it.first } ?: break; queue -= next; now = next.first; next.second() }
            now = end
        }
    }

    private inner class Side(offers: Boolean, private val clock: Clock, private val wire: (String) -> Unit) : VoiceMedia {
        val calls = mutableListOf<String>()
        var opened = 0; var live = false; var answers = true
        val link = VoiceLink(offers, wire, this, clock::later) {}
        override fun offer(epoch: Long) { opened++; live = true; calls += "offer$epoch"; if (answers) wire(VoiceSignal.Offer(epoch, sdp).encode()) }
        override fun answer(epoch: Long, sdp: String) { opened++; live = true; calls += "answer$epoch"; if (answers) wire(VoiceSignal.Answer(epoch, sdp).encode()) }
        override fun applyAnswer(epoch: Long, sdp: String) { calls += "applied$epoch" }
        override fun addIce(epoch: Long, ice: VoiceSignal.Ice) { calls += "ice$epoch" }
        override fun close() { live = false }
        fun receive(text: String) { VoiceSignal.decode(text)?.let(link::onSignal) }
    }

    private inner class Pair2 {
        val clock = Clock(); var open = true
        lateinit var host: Side; lateinit var joiner: Side
        init {
            host = Side(true, clock) { if (open) joiner.receive(it) }
            joiner = Side(false, clock) { if (open) host.receive(it) }
        }
        fun ready(side: Side, on: Boolean = true, muted: Boolean = false) = side.link.setLocal(VoiceSignal.State(on, muted, false))
        fun connect() { ready(host); ready(joiner); both(VoiceMediaState.CONNECTED) }
        fun both(state: VoiceMediaState) { host.link.onMedia(host.link.epoch, state); joiner.link.onMedia(joiner.link.epoch, state) }
    }

    @Test fun nothingConnectsUntilBothPlayersTurnVoiceOn() {
        val p = Pair2(); p.ready(p.host)
        p.clock.advance(120_000); assertEquals(0, p.host.opened + p.joiner.opened)
        assertEquals(VoiceLinkState.WAITING, p.host.link.state)
        p.ready(p.joiner)
        assertEquals(listOf("offer1", "applied1"), p.host.calls); assertEquals(listOf("answer1"), p.joiner.calls)
        p.both(VoiceMediaState.CONNECTED); assertEquals(VoiceLinkState.CONNECTED, p.joiner.link.state)
    }

    @Test fun orderOfTurningOnDoesNotMatter() { val p = Pair2(); p.ready(p.joiner); p.ready(p.host); assertEquals(1, p.host.opened); assertEquals(1, p.joiner.opened) }

    @Test fun mutingNeverRestartsTheConnection() {
        val p = Pair2(); p.connect()
        repeat(200) { p.ready(p.joiner, muted = it % 2 == 0) }
        assertEquals(1, p.host.opened); assertEquals(VoiceLinkState.CONNECTED, p.host.link.state); assertFalse(p.host.link.remote.muted)
    }

    @Test fun turningOffStopsBothSidesAndTurningOnAgainUsesANewAttempt() {
        val p = Pair2(); p.connect(); val old = p.host.link.epoch
        p.ready(p.joiner, on = false)
        assertFalse(p.host.live); assertFalse(p.joiner.live); assertEquals(VoiceLinkState.WAITING, p.host.link.state)
        p.clock.advance(120_000); assertEquals(1, p.host.opened)
        p.ready(p.joiner); assertTrue(p.host.link.epoch > old); assertEquals(2, p.joiner.opened)
    }

    @Test fun staleMessagesFromAnEarlierAttemptAreIgnored() {
        val p = Pair2(); p.connect(); p.both(VoiceMediaState.FAILED); p.clock.advance(2_000)
        val now = p.joiner.link.epoch; val opened = p.joiner.opened
        p.joiner.receive(VoiceSignal.Offer(now - 1, sdp).encode()); p.joiner.receive(VoiceSignal.Offer(now, sdp).encode())
        p.host.receive(VoiceSignal.Answer(now - 1, sdp).encode()); p.host.link.onMedia(now - 1, VoiceMediaState.FAILED)
        p.host.receive(VoiceSignal.Restart(now - 1).encode())
        assertEquals(opened, p.joiner.opened); assertEquals(1, p.host.calls.count { it == "applied$now" }); assertEquals(now, p.host.link.epoch)
    }

    @Test fun shortInterruptionRecoversWithoutANewConnection() {
        val p = Pair2(); p.connect(); p.both(VoiceMediaState.INTERRUPTED); assertEquals(VoiceLinkState.RECONNECTING, p.host.link.state)
        p.clock.advance(2_000); p.both(VoiceMediaState.CONNECTED); p.clock.advance(60_000); assertEquals(1, p.host.opened)
    }

    @Test fun longInterruptionReconnectsByItself() {
        val p = Pair2(); p.connect(); p.both(VoiceMediaState.INTERRUPTED); p.clock.advance(6_000)
        assertTrue(p.host.opened >= 2); p.both(VoiceMediaState.CONNECTED); assertEquals(VoiceLinkState.CONNECTED, p.host.link.state)
    }

    @Test fun joinerNoticingAFailureFirstRestartsTheHost() {
        val p = Pair2(); p.connect(); p.joiner.link.onMedia(p.joiner.link.epoch, VoiceMediaState.FAILED); p.clock.advance(1_500)
        assertEquals(2, p.host.opened); assertEquals(2, p.joiner.opened)
    }

    @Test fun aBrokenNetworkIsRetriedCalmly() {
        val p = Pair2(); p.host.answers = false; p.connect(); p.both(VoiceMediaState.FAILED)
        val before = p.host.opened; p.clock.advance(10 * 60_000L); val tries = p.host.opened - before
        assertTrue("$tries tries in ten minutes", tries in 10..30)
    }

    @Test fun closedLinkStaysClosed() {
        val p = Pair2(); p.connect(); p.host.link.close(); val opened = p.host.opened
        p.host.link.onMedia(1, VoiceMediaState.FAILED); p.host.receive("S|1|0|0"); p.clock.advance(60_000); assertEquals(opened, p.host.opened); assertFalse(p.host.live)
    }

    @Test fun signalsSurviveEncodingAndBadOnesAreRejected() {
        val ice = VoiceSignal.Ice(4, "0", 0, "candidate:1 1 udp 2122260223 192.168.1.2 5000 typ host")
        listOf(VoiceSignal.State(true, false, true), VoiceSignal.Offer(3, sdp), VoiceSignal.Answer(3, sdp), ice, ice.copy(mid = null), VoiceSignal.Restart(9))
            .forEach { assertEquals(it, VoiceSignal.decode(it.encode())) }
        listOf("", "S|", "S|1|2|0", "O|x|$sdp", "O|1|hello", "O|1|${sdp}m=video 9\r\n", "I|1|0|99|candidate:1 1 udp", "Z|1", "R|", "O|1|v=0" + "a".repeat(40_000))
            .forEach { assertNull(it.take(30), VoiceSignal.decode(it)) }
        assertEquals(VoiceSignal.State(true, true, false), VoiceSignal.decode("S|1|1|0|something new"))
    }

    @Test fun microphoneIsOpenOnlyWhenSomebodyCanHearIt() {
        fun mic(enabled: Boolean = true, muted: Boolean = false, deaf: Boolean = false, connected: Boolean = true, permitted: Boolean = true, call: Boolean = false) =
            VoicePolicy.microphone(enabled, muted, deaf, connected, permitted, call)
        assertEquals(MicState.LIVE, mic())
        assertEquals(MicState.OFF, mic(enabled = false)); assertEquals(MicState.MUTED, mic(muted = true)); assertEquals(MicState.MUTED, mic(deaf = true))
        assertEquals(MicState.READY, mic(connected = false)); assertEquals(MicState.DENIED, mic(permitted = false)); assertEquals(MicState.CALL, mic(call = true))
    }

    @Test fun olderVersionsStillPlayTogether() {
        assertEquals(CompatibilityResult.COMPATIBLE, MultiplayerCompatibility.evaluate(MultiplayerCompatibility.PLAY_VERSION, 1, "4.1", 1))
        assertEquals(1, VoicePolicy.capability(VoicePolicy.CAPABILITY_MESSAGE)); assertNull(VoicePolicy.capability("KEY|1")); assertNull(VoicePolicy.capability("VOICE_CAP|x"))
        assertTrue(SessionSecurityPolicy.validControlPayloadSize(VoicePolicy.CAPABILITY_MESSAGE.length))
    }

    @Test fun opusIsMonoWithRepairAndSilenceSaving() {
        val tuned = VoicePolicy.tuneOpus(sdp)
        assertEquals(1, Regex("a=fmtp:111").findAll(tuned).count())
        listOf("usedtx=1", "useinbandfec=1", "stereo=0", "maxaveragebitrate=32000").forEach { assertTrue(it, it in tuned) }
        assertTrue("usedtx=1" in VoicePolicy.tuneOpus(sdp.replace(Regex("a=fmtp[^\r]*\r\n"), ""))); assertEquals("v=0", VoicePolicy.tuneOpus("v=0"))
    }

    @Test fun voiceYieldsToTheGame() {
        assertEquals(32_000, VoicePolicy.bitrateBps(false, 0.0, 40.0)); assertEquals(24_000, VoicePolicy.bitrateBps(false, 5.0, 40.0)); assertEquals(16_000, VoicePolicy.bitrateBps(true, null, null))
        assertEquals(15_000L, VoicePolicy.retryDelayMs(50))
    }

    @Test fun echoControlFallsBackOnce() {
        assertTrue(VoicePolicy.useDeviceEcho(EchoMode.AUTO, true, false)); assertFalse(VoicePolicy.useDeviceEcho(EchoMode.AUTO, true, true))
        assertFalse(VoicePolicy.useDeviceEcho(EchoMode.AUTO, false, false)); assertFalse(VoicePolicy.useDeviceEcho(EchoMode.SOFTWARE, true, false))
        assertTrue(VoiceEchoCheck.describe(-60f, -62f, true).startsWith("Good")); assertTrue(VoiceEchoCheck.describe(-60f, -48f, true).startsWith("Fair")); assertTrue(VoiceEchoCheck.describe(-60f, -25f, true).startsWith("Strong"))
    }

    @Test fun voicesStayLouderThanTheGame() {
        assertEquals(1f, VoicePriority.gameShare(true, false, true)); assertEquals(1f, VoicePriority.gameShare(false, true, true))
        assertTrue(VoicePriority.gameShare(true, true, true) < VoicePriority.gameShare(true, true, false))
        var share = 1f; var steps = 0
        while (share > VoicePriority.TALKING) { share = VoicePriority.step(share, VoicePriority.TALKING); steps++ }
        assertEquals(VoicePriority.TALKING, share); assertTrue("$steps steps down", steps <= 4)
        steps = 0; while (share < 1f) { share = VoicePriority.step(share, 1f); steps++ }
        assertEquals(1f, share); assertTrue("$steps steps up", steps in 10..20)
        val db = { index: Int -> (index - 15) * 3f }
        assertEquals(12, VoicePriority.lowerIndex(15, db)); assertEquals(1, VoicePriority.lowerIndex(3, db)); assertEquals(1, VoicePriority.lowerIndex(1, db)); assertEquals(0, VoicePriority.lowerIndex(0, db))
        assertEquals(1f, VoicePriority.boost(0f)); assertTrue(VoicePriority.boost(9f) in 1.2f..1.6f)
    }

    @Test fun menuAndMovementButtonsCannotBecomeTheTalkButton() {
        listOf(0, 4, 19, 22, 108).forEach { assertFalse(VoicePolicy.validTalkKey(it)) }; assertTrue(VoicePolicy.validTalkKey(106))
        assertEquals(VoiceSettings.MAX_VOLUME, VoiceSettings(volume = 9f).normalized().volume); assertEquals(1f, VoiceSettings(volume = Float.NaN).normalized().volume)
    }
}
