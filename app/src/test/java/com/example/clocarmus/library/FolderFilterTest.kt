package com.example.clocarmus.library

import com.example.clocarmus.ui.player.FolderEntry
import com.example.clocarmus.ui.player.PlaylistLibrary
import com.example.clocarmus.ui.player.QueueOccurrence
import com.example.clocarmus.ui.player.TrackMenuEntry
import com.example.clocarmus.ui.player.TrackQueue
import com.example.clocarmus.ui.player.excludingTracks
import org.junit.Assert.*
import org.junit.Test
import java.io.ObjectStreamClass

class FolderFilterTest {
    @Test fun savedPlaylistPayloadRetainsItsSerializationVersion() {
        assertEquals(-5053976263570308773L, ObjectStreamClass.lookup(PlaylistLibrary::class.java).serialVersionUID)
    }

    @Test fun branchChangesClearExceptionsAndNewChildrenInherit() {
        val parent = listOf("a")
        val child = parent + "b"
        val filter = FolderFilter("root", true).checkBranch(parent, false).checkBranch(child, true)

        assertTrue(filter.checked(emptyList()))
        assertFalse(filter.checked(parent))
        assertTrue(filter.checked(child + "new"))
        assertFalse(filter.checked(parent + "new"))
        assertTrue(filter.checked(listOf("a/b"))) // An opaque ID, unrelated to the branch.
        assertFalse(filter.checkBranch(parent, false).checked(child))
        assertTrue(filter.checkBranch(emptyList(), true).overrides.isEmpty())
        assertFalse(filter.checkBranch(emptyList(), false).checked(child))
    }

    @Test fun excludedAncestorsAreVisibleOnlyAsPathsToIncludedFolders() {
        val root = FolderEntry("root", "Root")
        val parent = FolderEntry("a", "Parent", root.id)
        val child = FolderEntry("b", "Child", parent.id)
        val sibling = FolderEntry("c", "Sibling", parent.id)
        val files = listOf(FolderEntry("track", "Track", child.id, directory = false))
        val paths = folderFilterPaths(listOf(root, parent, child, sibling, FolderEntry("other", "Other")))
        val filter = FolderFilter(root.id, true, rootChecked = false).checkBranch(listOf(parent.id, child.id), true)

        assertFalse(filter.includes(paths.first { it.entry == parent }.path))
        assertTrue(filter.includes(paths.first { it.entry == child }.path))
        assertEquals(listOf(root.id, parent.id, child.id, "track"),
            filteredFolderTree(paths, files, filter, emptySet()).entries.map { it.id })
        assertTrue(filteredFolderTree(paths, emptyList(), filter.checkBranch(emptyList(), false), emptySet()).entries.isEmpty())
    }

    @Test fun snapshotTracksKeepRecordOrderIdsAndAvailabilityWithOrWithoutExclusions() {
        val available = libraryRecord("z", Availability.AVAILABLE)
        val excluded = libraryRecord("b", Availability.AVAILABLE)
        val unavailable = libraryRecord("a", Availability.DISCONNECTED)
        val snapshot = LibrarySnapshot(
            records = listOf(available, excluded, unavailable),
            folderFilter = FolderFilter(source = "root", enabled = true)
        )
        val first = available.track.copy(id = "z", available = true)
        val middle = excluded.track.copy(id = "b", available = true)
        val last = unavailable.track.copy(id = "a", available = false)

        assertEquals(listOf(first, middle, last), snapshot.tracks)
        val filtered = snapshot.withTracks(snapshot.records, setOf("b"))
        assertEquals(listOf(first, last), filtered.tracks)
        assertSame(snapshot.byId, filtered.byId)
        assertFalse(snapshot.sharesTrackInputsWith(filtered))
        assertNull(filtered.tracksById["b"])
        assertSame(excluded, filtered.byId["b"])
        assertSame(filtered, filtered.withTracks(filtered.records, setOf("b")))
    }

    @Test fun progressAndPlaylistUpdatesShareIndexesUntilRecordsChange() {
        val record = libraryRecord("a", Availability.AVAILABLE)
        val snapshot = LibrarySnapshot(records = listOf(record))
        val progress = snapshot.copy(summary = ScanSummary(running = true, elapsedMillis = 250))
        val edited = progress.copy(playlists = progress.playlists.create("Trip"), version = 1)
        for (copy in listOf(progress, edited)) {
            assertSame(snapshot.byId, copy.byId)
            assertSame(snapshot.tracks, copy.tracks)
            assertSame(snapshot.tracksById, copy.tracksById)
            assertTrue(snapshot.sharesTrackInputsWith(copy))
        }
        val offline = record.copy(availability = Availability.DISCONNECTED)
        val refreshed = edited.withTracks(listOf(offline), emptySet())
        assertFalse(edited.sharesTrackInputsWith(refreshed))
        assertSame(offline, refreshed.byId["a"])
        assertFalse(refreshed.tracksById.getValue("a").available)
        assertTrue(edited.tracksById.getValue("a").available)
    }

    @Test fun pruningPreservesSurvivingOccurrencesAndSelectsOnlyForward() {
        val keptBefore = QueueOccurrence("keep", "before")
        val firstExcluded = QueueOccurrence("exclude", "first-excluded")
        val unavailable = QueueOccurrence("offline", "offline")
        val keptAfter = QueueOccurrence("keep", "after")
        val secondExcluded = QueueOccurrence("exclude", "second-excluded")
        val entries = listOf(keptBefore, firstExcluded, unavailable, keptAfter, secondExcluded)
        val queue = TrackQueue(entries, firstExcluded.id, secondExcluded.id,
            scheduledIds = listOf(keptAfter.id, secondExcluded.id), replayIds = setOf(secondExcluded.id))

        val filtered = queue.excludingTracks(setOf("exclude")) { it != "offline" }
        assertEquals(listOf(keptBefore, unavailable, keptAfter), filtered.entries)
        assertEquals(filtered.entries, filtered.originalEntries)
        assertEquals(keptAfter, filtered.current)
        assertNull(filtered.stopAfterId)
        assertTrue(filtered.scheduledIds.isEmpty())
        assertTrue(filtered.replayIds.isEmpty())
        assertNull(queue.copy(currentId = secondExcluded.id).excludingTracks(setOf("exclude")) { true }.current)
        assertEquals(keptBefore, queue.copy(currentId = keptBefore.id).excludingTracks(setOf("exclude")) { true }.current)
    }

    private fun libraryRecord(id: String, availability: Availability) = LibraryRecord(
        id = id,
        location = id,
        uri = "content://tracks/$id",
        filename = "$id.mp3",
        size = 1,
        modified = 1,
        fingerprint = "",
        track = TrackMenuEntry("Track $id", "Artist", "Album", available = availability != Availability.AVAILABLE),
        importedAt = 1,
        paths = listOf(LibraryPath("root", emptyList(), emptyList())),
        availability = availability
    )
}
