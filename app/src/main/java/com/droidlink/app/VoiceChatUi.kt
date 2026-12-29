package com.droidlink.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Panel = Color(0xFF111411)
private val Edge = Color(0xFF244324)
private val Muted = Color(0xFFA9B1AA)
private val Danger = Color(0xFFFF6B6B)
private val Warning = Color(0xFFFFC857)

class VoiceActions(
    val enable: () -> Unit, val disable: () -> Unit, val mute: (Boolean) -> Unit, val deafen: (Boolean) -> Unit,
    val change: (VoiceSettings) -> Unit, val test: (Boolean) -> Unit, val endTest: () -> Unit,
    val bindTalkKey: () -> Unit, val floatingButton: (Boolean) -> Unit, val gameVolume: ((Float) -> Unit)?
)

/** Everything about voice chat in one place, reached from the session menu. */
@Composable fun VoicePanel(state: VoiceUi, settings: VoiceSettings, actions: VoiceActions, accent: Color, names: Map<Int, String>, gameVolume: Float,
                           binding: Boolean, host: Boolean, talkKeyName: String, onBack: () -> Unit) {
    var advanced by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color(0xE8000000)).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("VOICE CHAT", color = Color.White, fontWeight = FontWeight.Black, fontSize = 24.sp, letterSpacing = 2.sp)
        Card {
            Text(state.status, color = Color.White, fontWeight = FontWeight.Bold)
            if (state.enabled) Line("Your microphone", state.mic.label, if (state.mic == MicState.LIVE) accent else if (state.mic in setOf(MicState.MUTED, MicState.READY)) Muted else Warning)
            state.peers.forEach { (id, peer) -> Line(names[id] ?: "Player $id", peerText(peer), if (peer.speaking) accent else Muted) }
            if (!state.enabled) {
                Action("TURN ON VOICE CHAT", accent, enabled = state.available || host, onClick = actions.enable)
                Text("Turns on your microphone once the other player joins voice too. Nothing is recorded.", color = Muted, fontSize = 12.sp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Small(if (state.muted) "UNMUTE" else "MUTE", Modifier.weight(1f), accent, state.muted) { actions.mute(!state.muted) }
                    Small(if (state.deafened) "UNDEAFEN" else "DEAFEN", Modifier.weight(1f), accent, state.deafened) { actions.deafen(!state.deafened) }
                    Small("LEAVE", Modifier.weight(1f), Danger, false, actions.disable)
                }
                Text("Deafen silences the other players and your microphone.", color = Muted, fontSize = 12.sp)
            }
            if (state.loudEcho) Text("Your speaker is loud in your microphone. Lower the volume or use headphones so you are not cut off.", color = Warning, fontSize = 12.sp)
        }
        Card {
            Title("VOLUME", accent)
            VoiceSlider("Voice ${(settings.volume * 100).toInt()}%", settings.volume, 0f..VoiceSettings.MAX_VOLUME, accent) { actions.change(settings.copy(volume = it)) }
            actions.gameVolume?.let { VoiceSlider("Game ${(gameVolume * 100).toInt()}%", gameVolume, 0f..1f, accent, it) }
            Toggle("Voices louder than the game", settings.priority, accent) { actions.change(settings.copy(priority = it)) }
            Text(if (host) "While voice is connected, this lowers your device's media volume and puts it back afterwards. The other players' game volume is not affected."
                else "Halves the game while voice is connected, and lowers it more while someone talks.", color = Muted, fontSize = 12.sp)
            Line("Sound output", state.output, Muted)
        }
        Card {
            Title("MICROPHONE", accent)
            Choice(listOf(VoiceMode.OPEN_MIC to "Open mic", VoiceMode.PUSH_TO_TALK to "Push to talk"), settings.mode, accent) { actions.change(settings.copy(mode = it)) }
            if (settings.mode == VoiceMode.PUSH_TO_TALK) {
                Text(if (host) "Hold the floating button to talk while your game is open." else "Hold the TALK button on the screen, or choose a controller button.", color = Muted, fontSize = 12.sp)
                if (!host) {
                    Line("Controller button", if (binding) "Press a button…" else talkKeyName, if (binding) accent else Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Small(if (binding) "CANCEL" else "CHOOSE BUTTON", Modifier.weight(1f), accent, binding, actions.bindTalkKey)
                        Small("REMOVE", Modifier.weight(1f), accent, false) { actions.change(settings.copy(pushToTalkKey = 0)) }
                    }
                    Text("The chosen button is used only for talking and is not sent to the game.", color = Muted, fontSize = 12.sp)
                }
                Text("The microphone stays open in this mode so your first word is not cut off, but nothing is sent until you hold the button.", color = Muted, fontSize = 12.sp)
            } else VoiceSlider("Sensitivity ${settings.sensitivity}", settings.sensitivity.toFloat(), 0f..100f, accent) { actions.change(settings.copy(sensitivity = it.toInt())) }
            LevelMeter(state, accent)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Small(if (state.testing) "STOP TEST" else "TEST MICROPHONE", Modifier.weight(1f), accent, state.testing) { if (state.testing) actions.endTest() else actions.test(false) }
                Small("CHECK ECHO", Modifier.weight(1f), accent, false) { actions.test(true) }
            }
            Text(state.echoCheck.ifEmpty { "Check echo plays a short noise at your current volume and measures how much your microphone hears." }, color = Muted, fontSize = 12.sp)
        }
        if (host) Card {
            Toggle("Floating mic button over games", settings.floatingButton, accent, actions.floatingButton)
            Text("Tap to mute, or hold in push to talk. It is also visible to the players watching your screen. The notification has the same mute button.", color = Muted, fontSize = 12.sp)
        }
        Small(if (advanced) "HIDE ADVANCED" else "ADVANCED", Modifier.widthIn(max = 460.dp).fillMaxWidth(), accent, false) { advanced = !advanced }
        if (advanced) Card {
            Text("Noise suppression", color = Color.White)
            Choice(listOf(NoiseLevel.STANDARD to "Standard", NoiseLevel.LIGHT to "Light", NoiseLevel.OFF to "Off"), settings.noise, accent) { actions.change(settings.copy(noise = it)) }
            Text("Echo control", color = Color.White)
            Choice(listOf(EchoMode.AUTO to "Auto", EchoMode.DEVICE to "Device", EchoMode.SOFTWARE to "Software", EchoMode.OFF to "Off"), settings.echo, accent) { actions.change(settings.copy(echo = it)) }
            Line("In use", state.echoControl, Muted)
            Toggle("Automatic voice level", settings.autoGain, accent) { actions.change(settings.copy(autoGain = it)) }
            Toggle("Use Bluetooth headset microphone", settings.bluetoothMic, accent) { actions.change(settings.copy(bluetoothMic = it)) }
            Text("Most Bluetooth headsets lower the game's sound to phone quality while their microphone is on. Off uses this device's microphone.", color = Muted, fontSize = 12.sp)
            state.rttMs?.let { Line("Voice ping", "$it ms", Muted) }
            state.bufferMs?.let { Line("Receive buffer", "$it ms", Muted) }
            state.concealedPercent?.let { Line("Repaired sound", "%.1f%%".format(it), Muted) }
        }
        Action("BACK TO SESSION MENU", accent, filled = false, onClick = onBack)
    }
}

private fun peerText(peer: VoicePeerUi) = when {
    !peer.ready -> "Voice off"
    peer.deafened -> "Deafened"
    peer.muted -> "Muted"
    peer.speaking -> "Speaking"
    peer.link == VoiceLinkState.CONNECTED -> "Connected"
    peer.link == VoiceLinkState.WAITING -> "Waiting for you"
    peer.link == VoiceLinkState.RECONNECTING -> "Reconnecting…"
    else -> "Connecting…"
}

/**
 * Small voice status over the game picture. Tap it to mute. It shrinks to a dot when nothing happens. It uses only its
 * own space, so every other touch still goes to the game, and controller buttons never move to it.
 */
@Composable fun VoiceChip(state: VoiceUi, settings: VoiceSettings, accent: Color, names: Map<Int, String>, onMute: () -> Unit, onTalk: (Boolean) -> Unit) {
    if (!state.enabled) return
    val speaker = state.peers.entries.firstOrNull { it.value.speaking }
    val quiet = speaker == null && !state.speaking && state.mic == MicState.LIVE && state.connected && settings.mode == VoiceMode.OPEN_MIC
    var small by remember { mutableStateOf(false) }
    LaunchedEffect(quiet) { if (quiet) { kotlinx.coroutines.delay(4_000L); small = true } else small = false }
    val color = when { state.muted || state.deafened -> Danger; state.speaking || speaker != null -> accent; state.mic == MicState.LIVE -> accent.copy(alpha = .7f); else -> Warning }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Mute or unmute", onClick = onMute).background(Color(0xB0080B08)).border(1.dp, color.copy(alpha = .6f), RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp).semantics { contentDescription = state.mic.label },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(9.dp).background(color, CircleShape))
            if (!small) Text(when {
                state.deafened -> "DEAFENED"
                state.muted -> "MUTED"
                speaker != null -> names[speaker.key] ?: "Player ${speaker.key}"
                state.mic == MicState.LIVE -> if (state.speaking) "YOU" else "MIC ON"
                state.mic == MicState.READY -> if (state.peers.values.any { it.ready }) "CONNECTING" else "WAITING"
                else -> "MIC PROBLEM"
            }, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        if (settings.mode == VoiceMode.PUSH_TO_TALK && !state.muted && !state.deafened) Box(
            Modifier.clip(RoundedCornerShape(14.dp)).background(if (state.talking) accent else Color(0xB0080B08)).border(1.dp, accent, RoundedCornerShape(14.dp))
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); onTalk(true); try { waitForUpOrCancellation() } finally { onTalk(false) } } }
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) { Text("TALK", color = if (state.talking) Color.Black else accent, fontSize = 11.sp, fontWeight = FontWeight.Black) }
    }
}

@Composable private fun LevelMeter(state: VoiceUi, accent: Color) {
    val level = ((state.inputDb + 70f) / 60f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(12.dp).background(Color(0xFF050705), RoundedCornerShape(6.dp)).border(1.dp, Edge, RoundedCornerShape(6.dp))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(level).background(if (state.gateOpen) accent else Muted, RoundedCornerShape(6.dp)))
    }
    Text(if (state.inputDb <= -99f) "Start a test to see your level" else if (state.gateOpen) "Voice detected. This would be sent." else "Too quiet, or not speech. This is not sent.", color = Muted, fontSize = 12.sp)
}

@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
    .border(1.dp, Edge, RoundedCornerShape(14.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
@Composable private fun Title(text: String, accent: Color) = Text(text, color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 2.sp)
@Composable private fun Line(label: String, value: String, color: Color) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(label, color = Color.White); Text(value, Modifier.weight(1f), color = color, textAlign = androidx.compose.ui.text.style.TextAlign.End)
}
@Composable private fun Toggle(label: String, on: Boolean, accent: Color, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), color = Color.White); Switch(on, change, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = accent))
}
@Composable private fun VoiceSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, accent: Color, change: (Float) -> Unit) {
    Text(label, color = Color.White)
    Slider(value, change, valueRange = range, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
}
@Composable private fun <T> Choice(options: List<Pair<T, String>>, selected: T, accent: Color, choose: (T) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    options.forEach { (value, label) -> Small(label, Modifier.weight(1f), accent, value == selected) { choose(value) } }
}
@Composable private fun Small(label: String, modifier: Modifier, accent: Color, on: Boolean, onClick: () -> Unit) = OutlinedButton(onClick, modifier.height(44.dp), shape = RoundedCornerShape(11.dp),
    border = androidx.compose.foundation.BorderStroke(1.dp, if (on) accent else Color(0xFF466246)), contentPadding = PaddingValues(horizontal = 6.dp),
    colors = ButtonDefaults.outlinedButtonColors(containerColor = if (on) accent else Color.Transparent, contentColor = if (on) Color.Black else if (accent == Danger) Danger else Color.White)
) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
@Composable private fun Action(label: String, accent: Color, filled: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) = Button(onClick, Modifier.widthIn(max = 460.dp).fillMaxWidth().height(48.dp), enabled = enabled,
    shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = if (filled) accent else Color(0xFF171B17), contentColor = if (filled) Color.Black else accent)
) { Text(label, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp) }
