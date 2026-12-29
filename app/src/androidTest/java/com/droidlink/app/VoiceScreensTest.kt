package com.droidlink.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceScreensTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val green = Color(0xFF39FF14)
    private val connected = VoiceUi(enabled = true, mic = MicState.LIVE, speaking = true, inputDb = -28f, gateOpen = true, rttMs = 24, bufferMs = 48,
        concealedPercent = .2f, echoControl = "Built into this device", peers = mapOf(1 to VoicePeerUi(VoiceLinkState.CONNECTED, ready = true, speaking = true)))

    private fun picture(name: String) {
        ui.waitForIdle()
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val small = android.graphics.Bitmap.createScaledBitmap(shot, 420, 420 * shot.height / shot.width, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP).chunked(3_000)
            .forEachIndexed { i, part -> android.util.Log.i("ScreenPicture", "PIC $name $i $part"); Thread.sleep(3) }
    }

    @Test fun panelShowsStateAndReportsEveryChoice() {
        val calls = mutableListOf<String>()
        var state by mutableStateOf(VoiceUi(peers = mapOf(1 to VoicePeerUi(ready = true))))
        var settings by mutableStateOf(VoiceSettings())
        ui.setContent {
            VoicePanel(state, settings, VoiceActions({ calls += "on" }, { calls += "off" }, { calls += "mute$it" }, { calls += "deafen$it" }, { settings = it }, { calls += "test$it" }, { calls += "end" },
                { calls += "bind" }, { settings = settings.copy(floatingButton = it) }, { calls += "game" }), green, mapOf(1 to "Host"), .8f, false, host = false, talkKeyName = "None") { calls += "back" }
        }
        ui.onNodeWithText("Another player is waiting to talk").assertIsDisplayed()
        picture("voice-off")
        ui.onNodeWithText("TURN ON VOICE CHAT").performClick()
        state = connected
        ui.onNodeWithText("Voice connected").assertIsDisplayed(); ui.onNodeWithText("Speaking").assertIsDisplayed()
        picture("voice-on")
        ui.onNodeWithText("MUTE").performClick(); ui.onNodeWithText("DEAFEN").performClick()
        ui.onNodeWithText("Push to talk").performScrollTo().performClick(); ui.onNodeWithText("CHOOSE BUTTON").performScrollTo().performClick()
        picture("voice-talk")
        ui.onNodeWithText("CHECK ECHO").performScrollTo().performClick()
        ui.onNodeWithText("ADVANCED").performScrollTo().performClick(); ui.onNodeWithText("Light").performScrollTo().performClick(); ui.onNodeWithText("Software").performScrollTo().performClick()
        ui.onNodeWithText("BACK TO SESSION MENU").performScrollTo()
        picture("voice-advanced")
        ui.onNodeWithText("BACK TO SESSION MENU").performClick()
        assertEquals(listOf("on", "mutetrue", "deafentrue", "bind", "testtrue", "back"), calls)
        assertEquals(VoiceMode.PUSH_TO_TALK, settings.mode); assertEquals(NoiseLevel.LIGHT, settings.noise); assertEquals(EchoMode.SOFTWARE, settings.echo)
    }

    @Test fun chipTakesOnlyItsOwnTouches() {
        var game = 0; var mute = 0; val talk = mutableListOf<Boolean>()
        var settings by mutableStateOf(VoiceSettings())
        ui.setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFF203050)).testTag("game").pointerInput(Unit) { detectTapGestures { game++ } }) {
                Box(Modifier.padding(start = 10.dp, top = 60.dp)) { VoiceChip(connected, settings, green, mapOf(1 to "Host"), { mute++ }) { talk += it } }
            }
        }
        ui.onNodeWithText("Host").assertIsDisplayed(); picture("voice-chip")
        ui.onNodeWithText("Host").performClick(); assertEquals(1, mute); assertEquals(0, game)
        ui.onNodeWithTag("game").performTouchInput { click(Offset(width * .7f, height * .6f)) }; assertEquals(1, game)
        settings = settings.copy(mode = VoiceMode.PUSH_TO_TALK)
        ui.onNodeWithText("TALK").performTouchInput { down(center) }; ui.runOnIdle { assertEquals(listOf(true), talk) }
        ui.onNodeWithText("TALK").performTouchInput { up() }; ui.runOnIdle { assertEquals(listOf(true, false), talk) }
        assertEquals(1, game)
    }
}
