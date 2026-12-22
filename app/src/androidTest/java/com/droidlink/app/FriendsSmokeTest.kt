package com.droidlink.app

import android.content.Context
import android.content.pm.ActivityInfo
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

    private fun see(label: String) {
        try { ui.waitUntil(20_000) { shows(label) } }
        catch (error: Throwable) {
            ui.onRoot().printToLog("DroidLink")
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
            android.util.Log.w("DroidLink", "TEST_WAIT: tab $tab needed another tap after attempt ${attempt + 1}")
        }
        ui.onRoot().printToLog("DroidLink")
        error("Tab $tab never showed: $expected")
    }

    /** Controller highlight. Records a late arrival, and shows the screen if it never comes. */
    private fun highlighted(label: String) {
        fun there() = ui.onAllNodes(hasText(label) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        if (there()) return
        val on = ui.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text) }
        android.util.Log.w("DroidLink", "TEST_WAIT: highlight not on $label yet, focused=$on touchMode=${ui.activity.window.decorView.isInTouchMode} window=${ui.activity.hasWindowFocus()}")
        if (runCatching { ui.waitUntil(5_000) { there() } }.isSuccess) return
        ui.onRoot().printToLog("DroidLink")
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
        ui.onNodeWithText("Friend ID or @handle").performTextInput("@pilot")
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
}
