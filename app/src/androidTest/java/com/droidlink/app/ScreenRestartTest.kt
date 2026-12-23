package com.droidlink.app

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Closing the activity ends the session, so a system change during a game must not restart it. */
@RunWith(AndroidJUnit4::class)
class ScreenRestartTest {
    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }

    @Test fun switchingDarkModeKeepsTheSameScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var before: MainActivity? = null
            scenario.onActivity { before = it }
            for (mode in listOf("yes", "no", "yes", "no")) {
                shell("cmd uimode night $mode")
                val end = SystemClock.uptimeMillis() + 10_000
                var night = -1
                val wanted = if (mode == "yes") 0x20 else 0x10
                while (night != wanted && SystemClock.uptimeMillis() < end) {
                    SystemClock.sleep(200)
                    scenario.onActivity { night = it.resources.configuration.uiMode and 0x30 }
                }
                assertEquals("The change never reached the app", wanted, night)
                scenario.onActivity { assertSame("The screen was restarted", before, it) }
            }
        }
    }
}
