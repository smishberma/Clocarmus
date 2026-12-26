package com.example.clocarmus.ui.player

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class BrowserGroupsTest {
    private val compilation = AlbumIdentity("Road", "Various")
    private val tracks = listOf(
        TrackMenuEntry("Zulu", "Singer", "Road", id = "rock", albumArtist = "Various",
            genres = listOf("Rock"), trackNumber = 2),
        TrackMenuEntry("Amber", "Other", "Road", id = "jazz", albumArtist = "Various",
            genres = listOf("Jazz"), trackNumber = 1, available = false),
        TrackMenuEntry("Other", "Singer", "Road", id = "solo", genres = listOf("Jazz"))
    )

    @Test fun groupingRunsOffCallerAndOnlyBuildsRequestedIndexesOnce() = runBlocking {
        val caller = Thread.currentThread()
        val reads = AtomicInteger()
        val source = object : AbstractList<TrackMenuEntry>() {
            override val size = tracks.size
            override fun get(index: Int): TrackMenuEntry {
                assertNotSame(caller, Thread.currentThread())
                reads.incrementAndGet()
                return tracks[index]
            }
        }
        val groups = BrowserGroups(source)
        assertEquals(0, reads.get())
        val genreList = groups.page(BrowserDestination("genre-list"))
        assertEquals(listOf("Jazz", "Rock"), genreList.rows.map { it.title })
        assertSame(genreList, groups.page(BrowserDestination("genre-list")))
        assertEquals(tracks.size, reads.get())
        groups.page(BrowserDestination("genre-artists", genre = "rock"))
        groups.page(BrowserDestination("genre-albums", genre = "missing"))
        assertEquals(tracks.size, reads.get())
        val albums = groups.page(BrowserDestination("genre-albums", genre = "rock"))
        assertEquals(listOf(compilation), albums.albums.values.toList())
        assertEquals(2 * tracks.size, reads.get())
        val albumList = groups.page(BrowserDestination("album-list"))
        assertSame(albumList, groups.page(BrowserDestination("album-list")))
        groups.page(BrowserDestination("album-options", album = compilation))
        assertEquals(2 * tracks.size, reads.get())
    }

    @Test fun scopedArtistAlbumOpensWholeCompilationAndRefreshUsesNewLibrary() = runBlocking {
        val groups = BrowserGroups(tracks)
        val artist = BrowserDestination("albums", artist = "Singer", genre = "rock")
        val scoped = groups.page(artist)
        val identity = scoped.albums.getValue(scoped.rows.single().id)
        assertEquals(compilation, identity)
        assertEquals(listOf("rock"), groups.page(artist.copy(page = "tracks")).tracks.map { it.id })
        val destination = BrowserDestination("album-tracks", album = identity)
        val album = groups.page(destination)
        assertEquals(listOf("jazz", "rock"), album.tracks.map { it.id })
        assertFalse(album.tracks.first().available)
        val refreshed = BrowserGroups(tracks.drop(1)).page(destination)
        assertEquals(listOf("jazz"), refreshed.tracks.map { it.id })
    }
}
