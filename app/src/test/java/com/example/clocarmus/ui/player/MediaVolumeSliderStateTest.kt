package com.example.clocarmus.ui.player

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MediaVolumeSliderStateTest {
    @Test fun writesReadBackImmediatelyAndCoalesceMuteChecksWithBroadcasts() = runTest {
        val clock = BroadcastFrameClock()
        val volume = TestVolume()
        val slider = MediaVolumeSliderState(volume, CoroutineScope(backgroundScope.coroutineContext + clock), false)
        slider.sync(animateChange = false)

        slider.setFromSlider(.4f)
        slider.setFromSlider(.4f)
        slider.setFromSlider(.6f)
        repeat(5) { slider.requestSync() }
        assertEquals(.6f, slider.value)
        assertEquals(2, volume.writes)
        assertEquals(3, volume.levelReads)
        assertEquals(1, volume.muteReads)

        // A mute notification still updates the icon when the numeric level is unchanged.
        volume.explicitMute = true
        runCurrent()
        clock.sendFrame(16_000_000L)
        runCurrent()
        assertTrue(slider.isMuted)
        assertEquals(4, volume.levelReads)
        assertEquals(2, volume.muteReads)

        slider.requestSync()
        runCurrent()
        slider.stop()
        clock.sendFrame(32_000_000L)
        runCurrent()
        assertEquals(4, volume.levelReads)
    }

    private class TestVolume : MediaStreamVolume {
        var current = 2
        var explicitMute = false
        var levelReads = 0
        var muteReads = 0
        var writes = 0

        override fun maximum() = 10
        override fun level() = current.also { levelReads++ }
        override fun isMuted() = explicitMute.also { muteReads++ }
        override fun setLevel(level: Int) {
            writes++
            current = level
            explicitMute = false
        }
    }
}
