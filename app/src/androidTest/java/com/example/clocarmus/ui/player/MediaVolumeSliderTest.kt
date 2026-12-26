package com.example.clocarmus.ui.player

import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.test.InstrumentationTestCase
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.clocarmus.MainActivity
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
class MediaVolumeSliderTest : InstrumentationTestCase() {
    fun testExternalVolumeStepsAnimateAndSliderChangesApplyImmediately() {
        val context = instrumentation.targetContext
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val originalLevel = audio.getStreamVolume(stream)
        val originallyMuted = audio.isStreamMute(stream)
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
            val muteChanges = LinkedBlockingQueue<Boolean>()
            val parentCompositions = AtomicInteger()
            lateinit var slider: MediaVolumeSliderState
            instrumentation.runOnMainSync {
                assertEquals(stream, activity.volumeControlStream)
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        val volume = rememberMediaVolumeSlider(referencePreview = false)
                        MediaVolumeSlider(volume, Modifier.size(240.dp, 64.dp), 1f, remember { SliderPointers() }) {}
                        SideEffect { parentCompositions.incrementAndGet() }
                        LaunchedEffect(volume) {
                            slider = volume
                            snapshotFlow { volume.value }.collect { frames.add(it) }
                        }
                        LaunchedEffect(volume) {
                            snapshotFlow { volume.isMuted }.collect { muteChanges.add(it) }
                        }
                    }
                })
            }
            assertEquals(2f / maxLevel, frames.poll(5, TimeUnit.SECONDS) ?: -1f, 0.0001f)
            assertEquals(false, muteChanges.poll(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            val initialCompositions = parentCompositions.get()

            audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            assertAnimated(frames, 2f / maxLevel, 4f / maxLevel)
            assertEquals(4, audio.getStreamVolume(stream))

            audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            assertAnimated(frames, 4f / maxLevel, 3f / maxLevel)
            instrumentation.waitForIdleSync()
            assertEquals("Volume frames recomposed the parent", initialCompositions, parentCompositions.get())

            audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            assertEquals(true, muteChanges.poll(5, TimeUnit.SECONDS))
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            assertEquals(false, muteChanges.poll(5, TimeUnit.SECONDS))

            instrumentation.runOnMainSync {
                slider.setFromSlider(0f)
                assertEquals(0f, slider.value, 0.0001f)
                assertTrue(slider.isMuted)
            }
            assertEquals(0, audio.getStreamVolume(stream))
            instrumentation.runOnMainSync {
                slider.setFromSlider(1f)
                assertEquals(1f, slider.value, 0.0001f)
                assertFalse(slider.isMuted)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            audio.setStreamVolume(stream, originalLevel, 0)
            if (originallyMuted) audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
        }
    }

    fun testStoppedSliderIgnoresChangesAndCatchesUpOnStart() {
        val context = instrumentation.targetContext
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val originalLevel = audio.getStreamVolume(stream)
        val maxLevel = audio.getStreamMaxVolume(stream)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("reference_preview", true)
        )
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        lateinit var slider: MediaVolumeSliderState
        try {
            audio.setStreamVolume(stream, 2, 0)
            instrumentation.runOnMainSync {
                owner.lifecycle.currentState = Lifecycle.State.STARTED
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                            slider = rememberMediaVolumeSlider(referencePreview = false)
                        }
                    }
                })
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals(2f / maxLevel, slider.value, 0.0001f)
                owner.lifecycle.currentState = Lifecycle.State.CREATED
            }
            audio.setStreamVolume(stream, 3, 0)
            // Allow broadcasts and the 160 ms animation to run if a listener leaked.
            SystemClock.sleep(600)
            instrumentation.runOnMainSync {
                assertEquals(2f / maxLevel, slider.value, 0.0001f)
                owner.lifecycle.currentState = Lifecycle.State.STARTED
                assertEquals(3f / maxLevel, slider.value, 0.0001f)
            }
        } finally {
            instrumentation.runOnMainSync {
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
                activity.finish()
            }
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
