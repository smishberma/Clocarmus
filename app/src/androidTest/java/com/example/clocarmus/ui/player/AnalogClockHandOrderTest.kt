package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.test.InstrumentationTestCase
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.clocarmus.MainActivity

@Suppress("DEPRECATION")
class AnalogClockHandOrderTest : InstrumentationTestCase() {
    fun testClearMinimalSecondHandCoversMinuteHand() = assertSecondHandVisible {
        ClearMinimalClockFace(minuteOfDay = { 10 * 60 + 30 }, second = { 30 })
    }

    fun testDetailedSecondHandCoversMinuteHand() = assertSecondHandVisible {
        DetailedClockFace(minuteOfDay = { 10 * 60 + 30 }, second = { 30 })
    }

    private fun assertSecondHandVisible(face: @Composable () -> Unit) {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent { Box(Modifier.fillMaxSize()) { face() } }
            }
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                try {
                    // At 10:30:30 the two hands share a vertical segment below the pivot.
                    val segment = (screenshot.height * 0.68f).toInt()..(screenshot.height * 0.78f).toInt()
                    val center = screenshot.width / 2
                    val redRows = segment.count { y ->
                        (center - 4..center + 4).any { x ->
                            val pixel = screenshot.getPixel(x, y)
                            Color.red(pixel) >= 140 && Color.green(pixel) < 80 && Color.blue(pixel) < 80
                        }
                    }
                    if (redRows >= segment.count() * 0.9f) return
                } finally {
                    screenshot.recycle()
                }
                SystemClock.sleep(100)
            } while (SystemClock.uptimeMillis() < deadline)
            fail("The red second hand was obscured along the overlap with the minute hand")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
