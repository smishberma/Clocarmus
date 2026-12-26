package com.example.clocarmus.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One immutable result keeps rows, click targets and playback scope together. */
internal class GroupedPage(
    val rows: List<BrowserRow> = emptyList(),
    val tracks: List<TrackMenuEntry> = emptyList(),
    val albums: Map<String, AlbumIdentity> = emptyMap(),
    val genreName: String = "Unknown genre",
    val album: AlbumIdentity? = null
)

/** Shared across destinations for one library. Only the worker accesses the lazy indexes. */
internal class BrowserGroups(private val library: List<TrackMenuEntry>) {
    private val genres by lazy { indexGenres(library) }
    private val albums by lazy { indexAlbums(library) }
    private val genreList by lazy {
        GroupedPage(rows = orderGenres(genres.values).map {
            val count = it.members.size
            BrowserRow(it.key, it.name, "$count ${if (count == 1) "Track" else "Tracks"}")
        })
    }
    private val albumList by lazy { albumRows(orderAlbums(albums.values)) }

    suspend fun page(destination: BrowserDestination, preview: String? = null): GroupedPage =
        withContext(Dispatchers.Default) {
            val genre = destination.genre?.let { genres[genreKey(it)] }
            val name = genre?.name ?: "Unknown genre"
            when (destination.page) {
                "genre-list" -> genreList
                "genre-options", "genre-tracks" -> GroupedPage(tracks = genre?.tracks.orEmpty(), genreName = name)
                "genre-artists" -> GroupedPage(rows = artistRows(genre?.members.orEmpty()), genreName = name)
                "genre-albums" -> {
                    val entries = if (preview == "genre-albums") groupAlbums(demoAlbumTracks)
                        .filter { it.identity.title in listOf("Pebble", "Quartz", "Ripple", "Saffron", "Summit") }
                    else genreAlbums(genre?.members.orEmpty()) { albums }
                    albumRows(entries, name)
                }
                "album-list" -> if (preview == "albums")
                    albumRows(groupAlbums(demoAlbumTracks.filter { it.effectiveAlbumArtist == "Artist" })) else albumList
                "album-options", "album-tracks" -> {
                    val album = albums[destination.album]
                    GroupedPage(tracks = album?.tracks.orEmpty(), album = album?.identity)
                }
                "artists" -> GroupedPage(rows = artistRows(if (preview != null) demoArtistTracks else library))
                else -> {
                    val source = when {
                        preview != null -> demoArtistTracks
                        destination.genre != null -> genre?.members.orEmpty()
                        else -> library
                    }
                    val tracks = artistCollection(source, destination.artist.orEmpty(), destination.scope)
                    if (destination.page == "albums") albumRows(groupAlbums(tracks), artistPage = true)
                    else GroupedPage(tracks = tracks)
                }
            }
        }

    private fun artistRows(tracks: List<TrackMenuEntry>) = groupArtists(tracks).map {
        BrowserRow(it.name, it.name, albumCountLabel(it.distinctAlbumCount))
    }

    private fun albumRows(entries: Collection<AlbumEntry>, name: String = "Unknown genre", artistPage: Boolean = false) =
        GroupedPage(
            rows = entries.map { BrowserRow(it.identity.key, it.identity.title, if (artistPage) it.year else it.subtitle) },
            albums = entries.associate { it.identity.key to it.identity },
            genreName = name
        )
}

@Composable
internal fun rememberGroupedPage(groups: BrowserGroups, destination: BrowserDestination, preview: String?): GroupedPage? =
    key(destination, preview) {
        // Keep the mounted list and its scroll/search state during a library refresh.
        // Changing destination starts empty. A cancelled worker cannot publish into the next page.
        produceState<GroupedPage?>(null, groups) {
            value = groups.page(destination, preview)
        }.value
    }
