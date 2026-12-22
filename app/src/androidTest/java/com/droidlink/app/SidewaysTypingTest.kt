package com.droidlink.app

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * Typing with the screen sideways must leave the text box visible and the app at rest.
 * Reads the screen through accessibility: Compose test calls wait for an idle app and would hang on this fault.
 */
@RunWith(AndroidJUnit4::class)
class SidewaysTypingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun find(node: AccessibilityNodeInfo?, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (match(node)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), match)?.let { return it }
        return null
    }

    private fun waitFor(what: String, limit: Long = 20_000, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + limit
        while (SystemClock.uptimeMillis() < end) {
            find(instrumentation.uiAutomation.rootInActiveWindow, match)?.let { return it }
            SystemClock.sleep(200)
        }
        error("Never saw $what")
    }

    private fun label(text: String): (AccessibilityNodeInfo) -> Boolean = { it.text?.toString() == text && it.isVisibleToUser }

    private fun tap(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        checkNotNull(target).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    @Test fun textBoxStaysVisibleAndTheAppComesToRest() {
        check(BuildConfig.FRIENDS_LOCAL)
        instrumentation.targetContext.getSharedPreferences("droid_link_ui", Context.MODE_PRIVATE).edit()
            .putBoolean("animated_background", false).putBoolean("onboarding_complete", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            tap(waitFor("the FRIENDS button", match = label("FRIENDS")))
            val first = waitFor("the Friends page") { label("CONNECT FRIENDS")(it) || label("Add")(it) }
            if (first.text.toString() == "CONNECT FRIENDS") tap(first)
            tap(waitFor("the Add tab", match = label("Add")))
            val isBox: (AccessibilityNodeInfo) -> Boolean = { it.isEditable }
            tap(waitFor("the text box", match = isBox))
            scenario.onActivity { it.window.insetsController?.show(WindowInsets.Type.ime()) }

            var keyboard = 0
            var screen = 0
            val end = SystemClock.uptimeMillis() + 20_000
            while (keyboard == 0 && SystemClock.uptimeMillis() < end) {
                SystemClock.sleep(250)
                scenario.onActivity {
                    screen = it.window.decorView.height
                    keyboard = it.window.decorView.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom
                }
            }
            assertTrue("The keyboard never opened", keyboard > 0)
            SystemClock.sleep(3_000)

            val frames = AtomicInteger()
            val counter = ViewTreeObserver.OnDrawListener { frames.incrementAndGet() }
            scenario.onActivity { it.window.decorView.viewTreeObserver.addOnDrawListener(counter) }
            SystemClock.sleep(3_000)
            scenario.onActivity { it.window.decorView.viewTreeObserver.removeOnDrawListener(counter) }

            val box = Rect()
            val seen = find(instrumentation.uiAutomation.rootInActiveWindow) { it.isEditable }
            seen?.getBoundsInScreen(box)
            val shown = if (seen == null || !seen.isVisibleToUser) 0 else box.height()
            Log.i("DroidLink", "TEST_WAIT: sideways typing screen=$screen keyboard=$keyboard box=$box shown=$shown frames=${frames.get()}")
            val density = instrumentation.targetContext.resources.displayMetrics.density
            assertTrue("Only $shown px of the text box can be seen (screen $screen, keyboard $keyboard)", shown >= 40 * density)
            // A blinking cursor draws about twice a second.
            assertTrue("The app kept redrawing: ${frames.get()} frames in 3 seconds", frames.get() <= 15)
        }
    }
}
