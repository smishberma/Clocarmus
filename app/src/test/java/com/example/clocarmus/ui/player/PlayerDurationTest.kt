package com.example.clocarmus.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerDurationTest {
    @Test
    fun podcastTotalsUseHoursFromOneHourOnward() {
        assertEquals("3:05", formatPlayerDuration(185, podcasts = true))
        assertEquals("59:59", formatPlayerDuration(3599, podcasts = true))
        assertEquals("01:00:00", formatPlayerDuration(3600, podcasts = true))
        assertEquals("01:15:20", formatPlayerDuration(4520, podcasts = true))
        assertEquals("02:36:22", formatPlayerDuration(9382, podcasts = true))
    }

    @Test
    fun musicTotalsAndUnknownDurationsKeepTheirFormats() {
        assertEquals("156:22", formatPlayerDuration(9382, podcasts = false))
        assertEquals("--:--", formatPlayerDuration(null, podcasts = true))
    }
}
