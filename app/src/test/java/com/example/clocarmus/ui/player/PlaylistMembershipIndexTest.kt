package com.example.clocarmus.ui.player

import com.example.clocarmus.library.IndexedPlaylist
import com.example.clocarmus.library.LibraryPath
import com.example.clocarmus.library.PlaylistMembership
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlaylistMembershipIndexTest {
    private val file = IndexedPlaylist("source", "uri", "file", "Trip.m3u8",
        LibraryPath("source", emptyList(), emptyList()), "revision", emptyList())

    @Test fun indicatorUsesSavedMembershipAndFileRemovalUsesLastResolvedOccurrence() = runBlocking {
        val library = PlaylistLibrary(
            custom = listOf(SavedPlaylist("local", "Trip", listOf("custom"))),
            favorites = listOf(TimedTrack("favorite", 1)),
            imported = listOf(TimedTrack("imported", 2)), played = listOf(TimedTrack("played", 3))
        )
        val missing = file.copy(available = false, trackIds = PlaylistMembership.from(
            listOf("a", "a", null, null, "b", "b", "a", "a", null, null)))
        val index = PlaylistMembershipIndex.build(MembershipInputs(library, listOf(missing)))
        assertTrue(index.contains("a"))
        assertTrue(index.contains("favorite"))
        assertTrue(index.contains("custom"))
        assertFalse(index.contains("played"))
        assertFalse(index.contains("imported"))
        assertFalse(index.contains(library.custom.single(), "a"))
        assertEquals(7, index.lastIndex(missing, "a"))
        assertEquals(5, index.lastIndex(missing, "b"))
        assertEquals(-1, index.lastIndex(missing, "custom"))

        // The same file revision can resolve differently after the library changes.
        val resolved = missing.copy(available = true, trackIds = listOf("c", null, "c"))
        val updated = PlaylistMembershipIndex.build(MembershipInputs(PlaylistLibrary(), listOf(resolved)), index)
        assertFalse(updated.contains("a"))
        assertFalse(updated.contains("favorite"))
        assertFalse(updated.contains("custom"))
        assertTrue(updated.contains("c"))
        assertEquals(2, updated.lastIndex(resolved, "c"))
        val empty = PlaylistMembershipIndex.build(MembershipInputs(PlaylistLibrary(), emptyList()), updated)
        assertFalse(empty.contains("c"))
    }

    @Test fun changingTracksAndEditingAnotherFileNeverRescansUnchangedMembership() = runBlocking {
        var reads = 0
        val tracks = object : AbstractList<String>() {
            override val size = 1_000
            override fun get(index: Int): String {
                reads++
                return "song-$index"
            }
        }
        val first = file.copy(trackIds = tracks)
        val second = file.copy(location = "other", trackIds = listOf("other"))
        val library = PlaylistLibrary()
        val inputs = MembershipInputs(library, listOf(first, second))
        val index = PlaylistMembershipIndex.build(inputs)
        assertEquals(inputs, MembershipInputs(library.copy(played = listOf(TimedTrack("played", 1))), inputs.files))
        val after = PlaylistMembershipIndex.build(MembershipInputs(library, listOf(first, second.copy(
            trackIds = listOf("replacement")))), index)
        repeat(1_000) {
            assertTrue(after.contains("song-$it"))
            assertEquals(it, after.lastIndex(first, "song-$it"))
        }
        assertEquals(1_000, reads)
        assertFalse(after.contains("other"))
        assertTrue(after.contains("replacement"))
    }
}
