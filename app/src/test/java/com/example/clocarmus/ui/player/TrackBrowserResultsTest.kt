package com.example.clocarmus.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackBrowserResultsTest {
    @Test
    fun shuffleIdsReadOnlyTheRequestedRowsAndPreserveOrder() {
        var reads = 0
        val rows = object : AbstractList<TrackMenuEntry>() {
            override val size = 10_000
            override fun get(index: Int): TrackMenuEntry {
                reads++
                return TrackMenuEntry("Track", "Artist", "Album", id = "id-$index", available = index > 0)
            }
        }
        val results = TrackBrowserResults(rows, "", rows)
        assertEquals("id-1", results.firstPlayableId)
        assertEquals(2, reads)
        assertEquals(10_000, results.trackIds.size)
        assertEquals("id-9999", results.trackIds.last())
        assertEquals(3, reads)
    }

    @Test
    fun shuffleRequiresAnAvailableMatchInTheCurrentResults() {
        val tracks = listOf(
            TrackMenuEntry("Quartz", "Artist", "Album"),
            TrackMenuEntry("Amber", "Artist", "Album", available = false)
        )
        val all = TrackBrowserResults(tracks, "", tracks)
        assertTrue(all.canShuffle("", tracks))
        assertFalse(all.canShuffle("quartz", tracks))

        val quartz = all.search("quartz")
        assertTrue(quartz.canShuffle("quartz", tracks))
        assertFalse(quartz.canShuffle("amber", tracks))
        assertFalse(all.search("amber").canShuffle("amber", tracks))
        assertFalse(all.search("missing").canShuffle("missing", tracks))

        val disconnected = tracks.map { it.copy(available = false) }
        assertFalse(quartz.canShuffle("quartz", disconnected))
        assertFalse(TrackBrowserResults(disconnected, "", disconnected).canShuffle("", disconnected))
    }
}
