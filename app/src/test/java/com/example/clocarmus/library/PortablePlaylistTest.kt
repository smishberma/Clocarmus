package com.example.clocarmus.library

import com.example.clocarmus.ui.player.TrackMenuEntry
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.Charset

class PortablePlaylistTest {
    @Test fun identifiesPlaylistFilesByCaseInsensitiveExtension() {
        assertTrue(isPlaylistFile("trip.m3u"))
        assertTrue(isPlaylistFile("trip.live.M3U8"))
        assertTrue(isPlaylistFile(".m3u8"))
        assertFalse(isPlaylistFile("song.mp3"))
        assertFalse(isPlaylistFile("m3u8"))
        assertFalse(isPlaylistFile("trip.m3u8.bak"))
        assertFalse(isPlaylistFile("trip.m3u "))
    }

    @Test fun indexesMillionShortEntriesAndKeepsRepeatedOccurrencesCompact() {
        val bytes = "a.mp3\n".repeat(1_000_000).toByteArray()
        val document = PlaylistDocument.parse(bytes, "large.m3u8")
        assertEquals(1_000_000, document.paths.size)
        assertEquals("a.mp3", document.paths.last())
        val root = PlaylistRoot("music", emptyList())
        val index = PlaylistPaths(listOf(PlaylistTrackPath(root, listOf("a.mp3"), "song")))
        val ids = index.membership(document, root, emptyList())
        assertEquals(1_000_000, ids.size)
        assertEquals("song", ids[500_000])
        assertEquals(999_999, ids.lastIndexOf("song"))
        val output = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(output).use { it.writeObject(ids) }
        assertTrue(output.size() < 1024)
    }

    @Test fun compactMembershipPreservesRunBoundariesAndUnresolvedPositions() {
        val expected = listOf(null, null, "a", "a", "a", null, "b", "b", "a", "a")
        val ids = PlaylistMembership.from(expected)
        assertEquals(expected, ids)
        assertEquals(5, ids.lastIndexOf(null))
        assertEquals(9, ids.lastIndexOf("a"))
        assertEquals(-1, ids.lastIndexOf("missing"))
        assertTrue("b" in ids)
        assertEquals(emptyList<String?>(), PlaylistMembership.from(emptyList()))
    }

    @Test fun compactEditsPreserveUtf16MetadataCommentsAndMixedEndings() {
        val raw = "#header\r\n#EXTGRP:g\n#EXTINF:1,x\na.wav\n# gap\r\nb.wav\r\nc.wav"
        fun encoded(text: String) = byteArrayOf(-1, -2) + text.toByteArray(Charsets.UTF_16LE)
        val parsed = PlaylistDocument.parse(encoded(raw), "road.m3u")
        assertArrayEquals(encoded(raw), parsed.bytes())
        assertArrayEquals(encoded("#header\r\nb.wav\r\n# gap\r\nc.wav\r\n#EXTGRP:g\n#EXTINF:1,x\na.wav"),
            parsed.move(0, 2).bytes())
        assertArrayEquals(encoded("#header\r\n# gap\r\nb.wav\r\nc.wav"), parsed.remove(0).bytes())
        assertArrayEquals(encoded(raw + "\r\nd.wav"), parsed.append("d.wav").bytes())
    }

    @Test fun preservesBomLineEndingsAndMetadataWhileEditingIndividualOccurrences() {
        val original = "\uFEFF#EXTM3U\r\n#EXTINF:10,First\r\n..\\A.mp3\r\n#EXTINF:20,Second\r\n..\\A.mp3\r\nmissing.mp3"
        val parsed = PlaylistDocument.parse(original.toByteArray(), "trip.m3u8")
        assertArrayEquals(original.toByteArray(), parsed.bytes())
        assertEquals(listOf("..\\A.mp3", "..\\A.mp3", "missing.mp3"), parsed.paths)
        assertEquals("\uFEFF#EXTM3U\r\nmissing.mp3\r\n#EXTINF:10,First\r\n..\\A.mp3\r\n#EXTINF:20,Second\r\n..\\A.mp3",
            parsed.move(2, 0).bytes().toString(Charsets.UTF_8))
        assertEquals("\uFEFF#EXTM3U\r\n#EXTINF:20,Second\r\n..\\A.mp3\r\nmissing.mp3\r\nMusic/B.mp3",
            parsed.remove(0).append("Music/B.mp3").bytes().toString(Charsets.UTF_8))
    }

    @Test fun legacyPlaylistKeepsItsEncodingAndUnresolvedPaths() {
        val encoding = Charset.forName("windows-1252")
        val raw = "# comment\ncafé.mp3\nmissing.mp3\n".toByteArray(encoding)
        val parsed = PlaylistDocument.parse(raw, "pc.m3u")
        assertArrayEquals(raw, parsed.bytes())
        assertEquals(listOf("café.mp3", "missing.mp3"), parsed.paths)
        assertEquals("# comment\ncafé.mp3\nmissing.mp3\nnew.mp3\n", parsed.append("new.mp3").bytes().toString(encoding))
    }

    @Test fun matchesFromPlaylistDirectoryAndIgnoresDriveLettersWithoutCrossingUsbVolumes() {
        val music = PlaylistRoot("usb-one", listOf("Music"))
        val otherGrant = PlaylistRoot("usb-one", listOf("Other"))
        val otherDrive = PlaylistRoot("usb-two", listOf("Music"))
        val candidates = listOf(
            PlaylistTrackPath(music, listOf("Artist", "Song.mp3"), "A"),
            PlaylistTrackPath(otherGrant, listOf("Another.mp3"), "B"),
            PlaylistTrackPath(otherDrive, listOf("Artist", "Song.mp3"), "C")
        )
        val paths = PlaylistPaths(candidates)
        val directory = listOf("Lists")
        assertEquals("A", paths.resolve(music, directory, "..\\Artist/Song.mp3"))
        assertEquals("A", paths.resolve(music, directory, "X:\\MUSIC\\Artist\\SONG.mp3"))
        assertEquals("A", paths.resolve(music, directory, "Y:/Music/Artist/Song.mp3"))
        assertEquals("B", paths.resolve(music, directory, "../../Other/Another.mp3"))
        assertEquals("../../Other/Another.mp3", paths.relative(music, directory, "B", candidates))
        assertNull(paths.relative(music, directory, "C", candidates))
        assertNull(paths.resolve(music, directory, "../../../Music/Artist/Song.mp3"))
        assertNull(paths.resolve(music, directory, "//server/Music/Artist/Song.mp3"))
        assertNull(paths.resolve(music, directory, "https://host/Music/Artist/Song.mp3"))
        assertNull(paths.resolve(music, directory, "Music/Artist/Song.mp3"))
    }

    @Test fun windowsPathsWithMultipleDistinctCopiesAreUnresolved() {
        val root = PlaylistRoot("usb", listOf("Music"))
        val paths = PlaylistPaths(listOf(
            PlaylistTrackPath(root, listOf("Song.mp3"), "one"),
            PlaylistTrackPath(root, listOf("song.mp3"), "two"),
            PlaylistTrackPath(root, listOf("Song.mp3"), "one")
        ))
        assertNull(paths.resolve(root, emptyList(), "E:\\Music\\Song.mp3"))
        assertNull(paths.resolve(root, emptyList(), "SONG.mp3"))
        assertEquals("one", paths.resolve(root, emptyList(), "./Song.mp3"))
    }

    @Test fun exportsRelativePathsAcrossMixedStorageAndResolvesAfterCopy() {
        val internal = PlaylistRoot("primary", listOf("Library"))
        val usb = PlaylistRoot("usb", listOf("Audio"))
        val opaque = PlaylistRoot("provider", emptyList(), volumeRelative = false)
        val roots = mapOf("internal" to internal, "usb" to usb, "opaque" to opaque)
        fun record(source: String, folders: List<String>, filename: String) = LibraryRecord(
            source, source, source, filename, 0, 0, "",
            TrackMenuEntry(filename, "", ""), 0,
            listOf(LibraryPath(source, emptyList(), folders))
        )
        val first = record("internal", listOf("Music", "Rock"), "Café.mp3")
        val second = record("usb", listOf("Jazz"), "Blue.mp3")
        val third = record("opaque", listOf("Folk"), "Tune.mp3")
        val parent = usb.copy(directories = listOf("Audio", "Playlists"))
        val original = listOf(first, second, third, first)
        val references = original.map { exportTrackReference(parent, it, roots) }
        assertEquals(listOf("Music/Rock/Café.mp3", "../Jazz/Blue.mp3", "Folk/Tune.mp3", "Music/Rock/Café.mp3"), references)
        assertEquals("Jazz/Blue.mp3", exportTrackReference(null, second, roots))
        assertEquals("../Jazz/Missing.mp3",
            exportTrackReference(parent, null, roots, usb, emptyList(), "E:\\Audio\\Jazz\\Missing.mp3"))
        assertEquals("Jazz/Missing.mp3",
            exportTrackReference(null, null, roots, usb, emptyList(), "Jazz\\Missing.mp3"))

        val copyRoot = PlaylistRoot("another device", listOf("Moved"))
        val copyPaths = listOf(
            PlaylistTrackPath(copyRoot, listOf("Playlists", "Music", "Rock", "Café.mp3"), first.id),
            PlaylistTrackPath(copyRoot, listOf("Jazz", "Blue.mp3"), second.id),
            PlaylistTrackPath(copyRoot, listOf("Playlists", "Folk", "Tune.mp3"), third.id)
        )
        val index = PlaylistPaths(copyPaths)
        assertEquals(original.map { it.id }, references.map { index.resolve(copyRoot, listOf("Playlists"), it) })
    }

    @Test fun journalIdentifiesPartialWritesWithoutTreatingDifferentPcContentAsARecovery() {
        val before = "#EXTM3U\nold.mp3\n".toByteArray()
        val intended = "#EXTM3U\nnew-longer.mp3\n".toByteArray()
        val partial = intended.copyOfRange(0, before.size)
        val journal = PlaylistWrite(before, before, intended)
        assertTrue(journal.isInterrupted(partial))
        assertFalse(journal.isInterrupted(before))
        assertFalse(journal.isInterrupted(intended))
        assertFalse(journal.isInterrupted("edited-on-pc.mp3\n".toByteArray()))
        val recovery = PlaylistWrite(before, partial, before)
        assertTrue(recovery.isInterrupted(partial))
        assertFalse(recovery.isInterrupted(before))
    }
}
