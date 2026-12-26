package com.example.clocarmus.ui.player

import com.example.clocarmus.playback.shuffle.ShuffleCollection

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.clocarmus.R
import java.util.Locale

@Composable
internal fun AlbumsPane(
    grid: PlayerGrid, groups: BrowserGroups, destination: BrowserDestination, preview: String?,
    selectedTrackId: String?, playing: Boolean, inactivity: BrowsingReturnInactivity,
    onSearchVisibilityChanged: (Boolean) -> Unit, onBack: () -> Unit,
    onNavigate: (BrowserDestination) -> Unit,
    onSelectTrack: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit, onPlayAlbum: (List<TrackMenuEntry>, ShuffleCollection) -> Unit
) {
    val result = rememberGroupedPage(groups, destination, preview) ?: return PlayerBackButton(grid, onBack)
    val album = result.album
    if (destination.page == "album-options" && album != null) {
        ArtistDetailPane(grid, album.title, onBack, { onPlayAlbum(result.tracks, ShuffleCollection(kind = "album", album = album)) },
            { onNavigate(destination.copy(page = "album-tracks")) },
            { onNavigate(BrowserDestination("detail", artist = album.artist, scope = ArtistScope.ALBUM)) },
            album = true, onSearch = { onNavigate(destination.copy(page = "album-tracks", search = true)) },
            albumArtist = album.artist)
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(
        if (preview == "albums") AlbumIdentity("Saffron", "Artist").key else null) }
    val initialIndex = if (preview == "albums")
        result.rows.indexOfFirst { it.id == AlbumIdentity("Pebble", "Artist").key }.coerceAtLeast(0) else 0
    val scroll = rememberLazyListState(initialIndex)
    ObserveBrowserScroll(scroll, inactivity)
    val tracksPage = destination.page == "album-tracks"
    val results = rememberBrowserResults(result, tracksPage, query = query) {
        result.search(query, tracksPage, ::albumTrackRow)
    }
    ResetScrollForBrowserQuery(scroll, query, results?.query)
    val displayed = results?.content
    BrowserPane(grid, displayed?.rows.orEmpty(), if (tracksPage) selectedTrackId else selectedAlbum, playing, scroll, query,
        { query = it }, onSearchVisibilityChanged, { inactivity.cancel() }, onBack,
        onSelect = { id ->
            if (tracksPage && results != null) {
                onSelectTrack(id, results.content.tracks, ShuffleCollection(kind = "album", album = destination.album, query = results.query))
            } else {
                selectedAlbum = id
                displayed?.albums?.get(id)?.let {
                    onNavigate(BrowserDestination("album-options", album = it))
                }
            }
        }, heading = if (tracksPage) "ALBUM TRACKS" else "ALBUMS",
        subtitle = if (tracksPage && album != null) "${album.title.uppercase(Locale.ROOT)} by ${album.artist.uppercase(Locale.ROOT)}" else null,
        icon = R.drawable.menu_albums, searchName = if (tracksPage) "tracks" else "albums",
        trackRows = tracksPage, showPlayback = tracksPage, searchInitiallyOpen = destination.search,
        emptyMessage = if (results?.query == query) "No matching ${if (tracksPage) "tracks" else "albums"}" else "")
}
