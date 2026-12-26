package com.example.clocarmus.ui.player

import com.example.clocarmus.playback.shuffle.ShuffleCollection

import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import java.util.Locale

@Composable
internal fun GenreHeading(grid: PlayerGrid, name: String, subtitle: String? = null) {
    // Measure icon and text together so short and long genre names remain centered.
    Row(grid.place(60f, 166f, 880f, 48f), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.menu_genres), null, Modifier.size((48f * grid.scale).dp))
        Spacer(Modifier.width((22f * grid.scale).dp))
        PlayerLabel(name.uppercase(Locale.ROOT), Modifier.widthIn(max = (790f * grid.scale).dp)
            .height((48f * grid.scale).dp), 40f * grid.scale, bold = true, marquee = true)
    }
    subtitle?.let {
        PlayerLabel(it.uppercase(Locale.ROOT), grid.place(60f, 222f, 880f, 54f), 40f * grid.scale,
            bold = true, marquee = true)
    }
}

@Composable
internal fun GenresPane(
    grid: PlayerGrid, groups: BrowserGroups, destination: BrowserDestination, preview: String?,
    selectedTrackId: String?, playing: Boolean, inactivity: BrowsingReturnInactivity,
    onSearchVisibilityChanged: (Boolean) -> Unit, onBack: () -> Unit,
    onNavigate: (BrowserDestination) -> Unit,
    onSelectTrack: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit, onPlayAll: (List<TrackMenuEntry>, ShuffleCollection) -> Unit
) {
    val result = rememberGroupedPage(groups, destination, preview) ?: return PlayerBackButton(grid, onBack)
    val name = result.genreName
    val page = destination.page
    if (page == "genre-options") {
        // Reuse the established options geometry and supplied play/back assets.
        ArtistDetailPane(grid, name, onBack, { onPlayAll(result.tracks, ShuffleCollection(kind = "genre", genre = destination.genre)) },
            { onNavigate(destination.copy(page = "genre-tracks")) },
            { onNavigate(destination.copy(page = "genre-albums")) },
            genre = true, onArtists = { onNavigate(destination.copy(page = "genre-artists")) },
            onSearch = { onNavigate(destination.copy(page = "genre-tracks", search = true)) })
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(when (preview) {
        "genres" -> "alternative rock"; "genre-artists" -> "Ripple"; "genre-albums" -> AlbumIdentity("Saffron", "Artist").key
        else -> null
    }) }
    val scroll = rememberLazyListState()
    ObserveBrowserScroll(scroll, inactivity)
    val results = rememberBrowserResults(result, preview, page, query = query) {
        val source = when {
            preview == "genre-tracks" && page == "genre-tracks" -> GroupedPage(tracks = genreReferenceTracks)
            preview == "genres" && page == "genre-list" -> GroupedPage(rows = listOf(
                "Acoustic" to 4, "African" to 6, "Alternative Rock" to 9, "Classical" to 4, "Folk" to 2
            ).map { (title, count) -> BrowserRow(genreKey(title), title, "$count Tracks") })
            preview == "genre-artists" && page == "genre-artists" -> GroupedPage(rows = listOf(
                "Pebble" to 1, "Quartz" to 1, "Ripple" to 1, "Saffron" to 2, "Summit" to 3
            ).map { (title, count) -> BrowserRow(title, title, albumCountLabel(count)) })
            else -> result
        }
        source.search(query, trackRows = page == "genre-tracks")
    }
    ResetScrollForBrowserQuery(scroll, query, results?.query)
    val displayed = results?.content
    val searchName = when (page) {
        "genre-list" -> "genres"
        "genre-artists" -> "artists"
        "genre-albums" -> "albums"
        else -> "tracks"
    }
    BrowserPane(grid, displayed?.rows.orEmpty(), if (page == "genre-tracks") selectedTrackId else selected, playing,
        scroll, query, { query = it }, onSearchVisibilityChanged, { inactivity.cancel() }, onBack,
        onSelect = { id ->
            when (page) {
                "genre-list" -> { selected = id; onNavigate(BrowserDestination("genre-options", genre = id)) }
                "genre-artists" -> { selected = id; onNavigate(BrowserDestination("detail", artist = id, genre = destination.genre)) }
                "genre-albums" -> {
                    selected = id
                    displayed?.albums?.get(id)?.let {
                        onNavigate(BrowserDestination("album-options", album = it))
                    }
                }
                else -> if (results != null) onSelectTrack(id, results.content.tracks,
                    ShuffleCollection(kind = "genre", genre = destination.genre, query = results.query))
            }
        }, heading = "GENRES", icon = R.drawable.menu_genres,
        searchName = searchName,
        trackRows = page == "genre-tracks", showPlayback = page == "genre-tracks", showHeading = false, searchInitiallyOpen = destination.search,
        listTop = when (page) { "genre-tracks" -> 282f; "genre-artists" -> 301f; "genre-albums" -> 295f; else -> 293f },
        cancelSearchTop = if (page == "genre-list") 244f else 296f,
        emptyMessage = if (results?.query == query) "No matching $searchName" else "")
    GenreHeading(grid, if (page == "genre-list") "GENRES" else name,
        when (page) { "genre-artists" -> "ARTISTS"; "genre-albums" -> "ALBUMS"; "genre-tracks" -> "TRACKS"; else -> null })
}
