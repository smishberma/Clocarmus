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
    val tracksPage = destination.page == "year-tracks"
    var query by rememberSaveable { mutableStateOf("") }
    var selectedYear by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    ObserveBrowserScroll(scroll, inactivity)
    val page = rememberBrowserResults(library, destination, query = "") {
        if (tracksPage) GroupedPage(tracks = yearCollection(library, destination.year))
        else GroupedPage(rows = groupYears(library).map {
            val count = it.tracks.size
            BrowserRow(it.name, it.name, "$count ${if (count == 1) "Track" else "Tracks"}")
        })
    }?.content
    val results = if (page == null) null else rememberBrowserResults(page, tracksPage, query = query) {
        page.search(query, trackRows = tracksPage)
    }
    ResetScrollForBrowserQuery(scroll, query, results?.query)
    BrowserPane(grid, results?.content?.rows.orEmpty(), if (tracksPage) selectedTrackId else selectedYear, playing,
        scroll, query, { query = it }, onSearchVisibilityChanged, { inactivity.cancel() }, onBack,
        onSelect = { id ->
            if (tracksPage) {
                if (results != null) onSelectTrack(id, results.content.tracks,
                    ShuffleCollection(kind = "year", year = destination.year, query = results.query))
            } else {
                selectedYear = id
                onNavigate(BrowserDestination("year-tracks", year = id))
            }
        }, heading = if (tracksPage) "TRACKS" else "YEARS",
        subtitle = if (tracksPage) destination.year else null,
        icon = if (tracksPage) R.drawable.menu_all_tracks else R.drawable.menu_years_icon,
        searchName = if (tracksPage) "tracks" else "years",
        trackRows = tracksPage, showPlayback = tracksPage,
        showAlphabetIndicator = false,
        emptyMessage = when {
            results?.query != query -> ""
            tracksPage -> "No tracks found"
            else -> "No years found"
        })
}
