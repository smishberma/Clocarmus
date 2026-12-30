package com.example.clocarmus.ui

import android.content.Intent
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.clocarmus.MainActivity
import com.example.clocarmus.ui.player.MainPlayerInactivity
import com.example.clocarmus.ui.player.rememberMainPlayerInactivity
import com.example.clocarmus.ui.player.PlayerSlider
import com.example.clocarmus.ui.player.SliderPointers

private const val TEST_IDLE_MILLIS = 1_000L

@Suppress("DEPRECATION")
class InactivityDimmingTest : InstrumentationTestCase() {
    fun testWakeGesturesProtectTransportSlidersAndDialogDismissal() {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
        ) as MainActivity

        val dimming = InactivityDimming(idleMillis = TEST_IDLE_MILLIS)
        var controls: MainPlayerInactivity? = null
        var detach: (() -> Unit)? = null
        val playing = mutableStateOf(true)
        val volume = mutableStateOf(0.3f)
        val showDialog = mutableStateOf(false)
        var width = 0
        var height = 0

        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                detach = dimming.attach(activity.window)
                width = activity.window.decorView.width
                height = activity.window.decorView.height
                activity.setContent {
                    CompositionLocalProvider(LocalInactivityDimming provides dimming) {
                        val pointers = remember { SliderPointers() }
                        controls = rememberMainPlayerInactivity(enabled = true, pointers = pointers)
                        Box(Modifier.fillMaxSize().inactivityOverlay(dimming).background(Color.White)) {
                            Button(onClick = { playing.value = !playing.value }, modifier = Modifier.align(Alignment.Center)) {
                                Text(if (playing.value) "Pause" else "Play")
                            }
                            PlayerSlider(volume.value, { volume.value = it },
                                Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).fillMaxWidth().height(48.dp),
                                label = "Volume", scale = 0.5f, volume = true,
                                pointers = pointers)
                            if (showDialog.value) ClocarmusAlertDialog(
                                onDismissRequest = { showDialog.value = false },
                                title = { Text("Inactivity test dialog") },
                                confirmButton = { TextButton(onClick = { showDialog.value = false }) { Text("Close") } },
                            )
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            val centerX = width / 2f
            val centerY = height / 2f
            await(timeoutMillis = 15_000) { (controls?.opacity ?: 1f) <= 0.201f }
            instrumentation.runOnMainSync {
                dimming.setEnabled(true)
                dimming.setResumed(true)
            }
            await { dimming.opacity > 0f }
            val wakeDown = SystemClock.uptimeMillis()
            touch(wakeDown, MotionEvent.ACTION_DOWN, centerX, centerY)
            await { dimming.opacity == 0f }
            instrumentation.runOnMainSync { assertEquals("Wake must reveal faded controls", 1f, controls?.opacity) }
            SystemClock.sleep(TEST_IDLE_MILLIS + 200)
            instrumentation.runOnMainSync {
                assertEquals("Dimming must wait for release", 0f, dimming.opacity)
                assertTrue(playing.value)
            }
            touch(wakeDown, MotionEvent.ACTION_UP, centerX, centerY)
            instrumentation.runOnMainSync { assertTrue("Wake tap must preserve playback", playing.value) }
            tap(centerX, centerY)
            await { !playing.value }

            await { dimming.opacity == 0.7f }
            val sliderY = height - 64 * activity.resources.displayMetrics.density
            fun dragSlider() {
                val dragDown = SystemClock.uptimeMillis()
                touch(dragDown, MotionEvent.ACTION_DOWN, width * 0.3f, sliderY)
                touch(dragDown, MotionEvent.ACTION_MOVE, width * 0.8f, sliderY)
                touch(dragDown, MotionEvent.ACTION_UP, width * 0.8f, sliderY)
            }
            dragSlider()
            instrumentation.runOnMainSync { assertEquals("Wake drag must preserve volume", 0.3f, volume.value) }

            dragSlider()
            await { volume.value > 0.6f }

            instrumentation.runOnMainSync { showDialog.value = true }
            await { !activity.hasWindowFocus() }
            await { dimming.opacity == 0.7f }
            tap(30f, 30f)
            instrumentation.runOnMainSync {
                assertEquals(0f, dimming.opacity)
                assertTrue("Wake tap outside must preserve dialog", showDialog.value)
            }
            tap(30f, 30f)
            await { !showDialog.value }
        } finally {
            instrumentation.runOnMainSync {
                dimming.setResumed(false)
                detach?.invoke()
                activity.finish()
            }
        }
    }

    private fun await(timeoutMillis: Long = 5_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            instrumentation.runOnMainSync { ready = condition() }
            if (ready) return
            SystemClock.sleep(25)
        }
        fail("Timed out waiting for dimming or input state")
    }

    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, x, y)
        touch(down, MotionEvent.ACTION_UP, x, y)
    }

    private fun touch(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }
}
