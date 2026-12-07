package com.example.clocarmus.ui.player

import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.test.InstrumentationTestCase
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import com.example.clocarmus.MainActivity
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
class MediaVolumeSliderTest : InstrumentationTestCase() {
    fun testExternalVolumeStepsAnimateAndSliderChangesApplyImmediately() {
        val context = instrumentation.targetContext
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val originalLevel = audio.getStreamVolume(stream)
        val maxLevel = audio.getStreamMaxVolume(stream)
        assertTrue(maxLevel >= 4)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("reference_preview", true)
        )
        try {
            audio.setStreamVolume(stream, 2, 0)
            val frames = LinkedBlockingQueue<Float>()
            lateinit var slider: MediaVolumeSliderState
            instrumentation.runOnMainSync {
                assertEquals(stream, activity.volumeControlStream)
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        val volume = rememberMediaVolumeSlider(referencePreview = false)
                        LaunchedEffect(volume) {
                            slider = volume
                            snapshotFlow { volume.value }.collect { frames.add(it) }
                        }
                    }
                })
            }
            assertEquals(2f / maxLevel, frames.poll(5, TimeUnit.SECONDS) ?: -1f, 0.0001f)

            audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            assertAnimated(frames, 2f / maxLevel, 4f / maxLevel)
            assertEquals(4, audio.getStreamVolume(stream))

            audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            assertAnimated(frames, 4f / maxLevel, 3f / maxLevel)

            instrumentation.runOnMainSync {
                slider.setFromSlider(0f)
                assertEquals(0f, slider.value, 0.0001f)
            }
            assertEquals(0, audio.getStreamVolume(stream))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            audio.setStreamVolume(stream, originalLevel, 0)
        }
    }

    private fun assertAnimated(frames: LinkedBlockingQueue<Float>, from: Float, to: Float) {
        var intermediate = false
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            val value = frames.poll(100, TimeUnit.MILLISECONDS) ?: continue
            if (value == to) {
                assertTrue("The fill jumped directly from $from to $to", intermediate)
                return
            }
            if (value > minOf(from, to) && value < maxOf(from, to)) intermediate = true
        }
        fail("The fill never reached $to")
    }
}
