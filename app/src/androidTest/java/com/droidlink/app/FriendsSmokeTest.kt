package com.droidlink.app

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.input.key.Key
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FriendsSmokeTest {
    companion object {
        /** The menu background redraws 20 times a second, so Espresso could wait forever for an idle app. */
        @JvmStatic @BeforeClass fun useStillBackground() {
            InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("droid_link_ui", Context.MODE_PRIVATE)
                .edit().putBoolean("animated_background", false).commit()
        }
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    /** Logs layout, highlight, keyboard and touch state without changing anything. */
    private fun describeScreen(why: String) {
        var line = ""
        ui.runOnUiThread {
            val decor = ui.activity.window.decorView
            val insets = decor.rootWindowInsets
            line = "size=${decor.width}x${decor.height} touchMode=${decor.isInTouchMode} window=${decor.hasWindowFocus()} view=${decor.findFocus()?.javaClass?.simpleName}" +
                if (android.os.Build.VERSION.SDK_INT >= 30) " keyboard=${insets.getInsets(android.view.WindowInsets.Type.ime()).bottom}" else ""
        }
        val nodes = ui.onAllNodes(SemanticsMatcher("text or highlight") {
            it.config.contains(SemanticsProperties.Text) || it.config.getOrNull(SemanticsProperties.Focused) == true
        }).fetchSemanticsNodes().joinToString("; ") {
            "${it.config.getOrNull(SemanticsProperties.Text)}${if (it.config.getOrNull(SemanticsProperties.Focused) == true) "*" else ""}@${it.boundsInRoot}"
        }
        android.util.Log.w("DroidLink", "TEST_WAIT: $why $line nodes=$nodes")
    }

    private fun see(label: String) {
        try { ui.waitUntil(20_000) { shows(label) } }
        catch (error: Throwable) {
            describeScreen("never saw $label")
            throw error
        }
    }

    private fun shows(label: String) = ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

    /** A tap can be lost while the screen rotates. Repeat it, record that, and show the screen if it never works. */
    private fun openTab(tab: String, expected: String) {
        repeat(3) { attempt ->
            ui.waitForIdle()
            ui.onNodeWithText(tab).performScrollTo().performClick()
            if (runCatching { ui.waitUntil(6_000) { shows(expected) } }.isSuccess) return
            describeScreen("tab $tab needed another tap after attempt ${attempt + 1}")
        }
        ui.onRoot().printToLog("DroidLink")
        error("Tab $tab never showed: $expected")
    }

    /** Controller highlight. Records a late arrival, and shows the screen if it never comes. */
    private fun highlighted(label: String) {
        fun there() = ui.onAllNodes(hasText(label) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        if (there()) return
        describeScreen("highlight not on $label yet")
        if (runCatching { ui.waitUntil(5_000) { there() } }.isSuccess) return
        describeScreen("highlight never on $label")
        error("The highlight never reached $label")
    }

    @Test fun localOnlyConnectAndNavigate() {
        check(BuildConfig.FRIENDS_LOCAL && FirebaseApp.getInstance().options.projectId == "demo-droidlink")
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText("SKIP").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText("FRIENDS").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText("SKIP").fetchSemanticsNodes().isNotEmpty()) ui.onNodeWithText("SKIP").performClick()
        see("FRIENDS")
        ui.onNodeWithText("FRIENDS").performClick()
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText("CONNECT FRIENDS").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText("Requests").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText("CONNECT FRIENDS").fetchSemanticsNodes().isNotEmpty()) {
            see("CONNECT FRIENDS")
            ui.onNodeWithText("CONNECT FRIENDS").performScrollTo().performClick()
        }
        see("Requests")
        val uid = requireNotNull(FirebaseAuth.getInstance().uid)
        ui.onNodeWithText("Add").performScrollTo().performClick()
        see("FIND PLAYER")
        ui.onNodeWithText("Name, @handle or Friend ID").performTextInput("@pilot")
        ui.onNodeWithText("FIND PLAYER").assertIsEnabled()
        ui.runOnUiThread { ui.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        ui.waitUntil(10_000) { ui.activity.resources.configuration.screenWidthDp > ui.activity.resources.configuration.screenHeightDp }
        openTab("Requests","No pending requests on this page.")
        highlighted("Requests")
        ui.onNodeWithText("Requests").performKeyInput { pressKey(Key.DirectionRight) }
        highlighted("Add")
        ui.onNodeWithText("Add").performKeyInput { pressKey(Key.DirectionCenter) }
        see("FIND PLAYER")
        ui.onNodeWithText("Account").performScrollTo().performClick()
        see("COPY FRIEND ID")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("SIGN OUT"))
        ui.onNodeWithText("SIGN OUT").performClick()
        see("Cancel")
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(uid, FirebaseAuth.getInstance().uid)
        ui.activityRule.scenario.recreate()
        see("FRIENDS")
        ui.onNodeWithText("FRIENDS").performClick()
        see("Requests")
        ui.onNodeWithText("Account").performScrollTo().performClick()
        see(uid)
        assertEquals(uid, FirebaseAuth.getInstance().uid)
    }

    /** Prints a small picture of the screen to the log, so the layout can be checked from a CI run. */
    private fun picture(name: String) {
        ui.waitForIdle()
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val small = android.graphics.Bitmap.createScaledBitmap(shot, 360, 360 * shot.height / shot.width, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP).chunked(3_000)
            .forEachIndexed { i, part -> android.util.Log.i("ScreenPicture", "PIC $name $i $part") }
    }

    /** Every free seat offers an invite, before and without a private lobby. */
    @Test fun hostLobbyOffersInvitesOnFreeSeats() {
        ui.waitUntil(15_000) { shows("SKIP") || shows("HOST") }
        if (shows("SKIP")) ui.onNodeWithText("SKIP").performClick()
        see("HOST")
        ui.onNodeWithText("HOST").performClick()
        see("START HOST")
        assertEquals(3, ui.onAllNodesWithText("INVITE").fetchSemanticsNodes().size)
        picture("lobby")
        ui.onAllNodesWithText("INVITE")[0].performScrollTo().performClick()
        see("Invite friends")
        ui.waitUntil(20_000) { shows("CONNECT FRIENDS") || shows("No friends to show yet. Add friends from the Friends tab first.") }
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("‹ BACK").performScrollTo().performClick()
        see("FRIENDS")
        ui.onNodeWithText("FRIENDS").performClick()
        ui.waitUntil(15_000) { shows("CONNECT FRIENDS") || shows("Add") }
        if (shows("Add")) {
            ui.onNodeWithText("Add").performScrollTo().performClick()
            see("FIND PLAYER")
            picture("add")
        }
    }
}
