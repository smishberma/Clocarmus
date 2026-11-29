package com.example.clocarmus.ui.player

import com.example.clocarmus.library.*
import com.example.clocarmus.playback.shuffle.ShuffleCollection
import org.junit.Assert.*
import org.junit.Test

class YearsTest {
    private fun track(id: String, year: String?, title: String = id) =
        TrackMenuEntry(title, "Artist", "Shared album", year, id = id)

    @Test fun groupsOwnMetadataNewestFirstAndUnknownLastWithoutBorrowingAlbumYear() {
        val tracks = listOf(track("old", "1999"), track("new", "2024-06-15"),
            track("copy", "2024").copy(available = false), track("missing", null),
            track("blank", " "), track("invalid", "12345"), track("text", "invalid"))
        val years = groupYears(tracks)
        assertEquals(listOf("2024", "1999", UNKNOWN_YEAR), years.map { it.name })
        assertEquals(listOf("copy", "new"), years.first().tracks.map { it.id })
        assertFalse(years.first().tracks.first().available)
        assertEquals(4, years.last().tracks.size)
        assertTrue(groupYears(emptyList()).isEmpty())
        assertTrue(yearCollection(tracks, "2000").isEmpty())
    }

    @Test fun yearPlaybackResolvesOnlyMatchingTitlesAndAvailabilityAcrossRefresh() {
        val tracks = listOf(track("a", "2004", "Sunrise"), track("b", "2004-01-02", "Sunset"),
            track("c", "2005", "Sunshine"), track("d", null, "Sun"),
            track("e", "2004", "Moon"), track("f", "2004", "Sun").copy(available = false))
        val snapshot = LibrarySnapshot(records = tracks.map {
            LibraryRecord(it.id, it.id, "content://${it.id}", it.title, 1, 1, "", it, 1, emptyList(),
                if (it.available) Availability.AVAILABLE else Availability.DISCONNECTED)
        }, ready = true)
        val source = ShuffleCollection(kind = "year", year = "2004", query = "sun")
        assertEquals(listOf("a", "b"), source.resolve(snapshot, emptyList()))
        assertEquals(listOf("f", "a", "b"), source.resolve(snapshot, emptyList(), eligibleOnly = false))
        assertEquals(listOf("d"), source.copy(year = UNKNOWN_YEAR).resolve(snapshot, emptyList()))
        assertNotEquals(source.key, source.copy(year = "2005").key)
        assertEquals(source.key, source.copy(query = "SUN").key)
        assertEquals("a", playableTrack(yearCollection(tracks, "2004"), "f")?.id)
        assertNull(playableTrack(yearCollection(tracks, "2006"), "a"))
    }
}
