package com.example.clocarmus.ui.player

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.clocarmus.R
import com.example.clocarmus.playback.shuffle.ShuffleCollection

/** The destination state holder keeps each year's search and scroll independent. */
@Composable
internal fun YearsPane(
    grid: PlayerGrid, destination: BrowserDestination,
    selectedTrackId: String?, playing: Boolean, inactivity: BrowsingReturnInactivity,
    onSearchVisibilityChanged: (Boolean) -> Unit, onBack: () -> Unit,
    onNavigate: (BrowserDestination) -> Unit,
    onSelectTrack: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit
) {
    val library = LocalLibraryTracks.current
    val years = remember(library) { groupYears(library) }
    val tracksPage = destination.page == "year-tracks"
    var query by rememberSaveable { mutableStateOf("") }
    var selectedYear by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    ObserveBrowserScroll(scroll, inactivity)
    var previousQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (previousQuery != query) scroll.scrollToItem(0)
        previousQuery = query
    }
    val members = remember(library, destination.year) { yearCollection(library, destination.year) }
    val tracks = remember(members, query) { members.filter { it.title.contains(query, true) } }
    val rows = if (tracksPage) tracks.map { BrowserRow(it.id, it.title, "${it.artist} - ${it.album}") }
        else years.filter { it.name.contains(query, true) }.map {
            BrowserRow(it.name, it.name, "${it.tracks.size} ${if (it.tracks.size == 1) "Track" else "Tracks"}")
        }
    BrowserPane(grid, rows, if (tracksPage) selectedTrackId else selectedYear, playing,
        scroll, query, { query = it }, onSearchVisibilityChanged, { inactivity.cancel() }, onBack,
        onSelect = { id ->
            if (tracksPage) onSelectTrack(id, tracks, ShuffleCollection(kind = "year", year = destination.year, query = query))
            else {
                selectedYear = id
                onNavigate(BrowserDestination("year-tracks", year = id))
            }
        }, heading = if (tracksPage) "TRACKS" else "YEARS",
        subtitle = if (tracksPage) destination.year else null,
        icon = if (tracksPage) R.drawable.menu_all_tracks else R.drawable.menu_years_icon,
        searchName = if (tracksPage) "tracks" else "years",
        trackRows = tracksPage, showPlayback = tracksPage, proportionalScrollbar = tracksPage,
        showAlphabetIndicator = false,
        emptyMessage = if (tracksPage) "No tracks found" else "No years found")
}
