package com.droidlink.app

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GhostDisplayPreferenceTest {
    @Test fun scopedPreferenceRendersAndRestoresWindowMode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val start = System.currentTimeMillis()
        val activity = instrumentation.startActivitySync(Intent(context, RenderProbeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", "policy").putExtra("trial", 98))
        try {
            val file = File(context.filesDir, "ghost-render-policy-98.json")
            val deadline = SystemClock.uptimeMillis() + 15000
            var report: JSONObject? = null
            while (SystemClock.uptimeMillis() < deadline) {
                if (file.exists()) {
                    val candidate = runCatching { JSONObject(file.readText()) }.getOrNull()
                    if (candidate != null && candidate.optLong("recordedAtEpochMs") >= start) { report = candidate; break }
                }
                SystemClock.sleep(100)
            }
            val result = requireNotNull(report) { "Render report timeout" }
            assertTrue(result.isNull("error"))
            assertEquals(330, result.getInt("completedCallbacks"))
            assertEquals(result.getInt("previousWindowModeId"), result.getInt("restoredWindowModeId"))
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
}
