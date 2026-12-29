package com.example.clocarmus.ui.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class BrowserResults<T>(val query: String, val content: T)

@Composable
internal fun <T> rememberBrowserResults(
    vararg inputs: Any?,
    query: String,
    calculate: suspend () -> T
): BrowserResults<T>? = produceState<BrowserResults<T>?>(null, query, *inputs) {
    // A superseded calculation is cancelled at the dispatcher boundary before it can publish.
    value = withContext(Dispatchers.Default) { BrowserResults(query, calculate()) }
}.value

@Composable
internal fun ResetScrollForBrowserQuery(scroll: LazyListState, requestedQuery: String, appliedQuery: String?) {
    var previousQuery by rememberSaveable { mutableStateOf(requestedQuery) }
    LaunchedEffect(appliedQuery) {
        if (appliedQuery != null && previousQuery != appliedQuery) {
            scroll.scrollToItem(0)
            previousQuery = appliedQuery
        }
    }
}

internal fun trackBrowserRow(track: TrackMenuEntry): BrowserRow =
    BrowserRow(track.id, track.title, "${track.artist} - ${track.album}")

internal fun GroupedPage.search(
    query: String, trackRows: Boolean, rowForTrack: (TrackMenuEntry) -> BrowserRow = ::trackBrowserRow
): GroupedPage {
    if (!trackRows && query.isEmpty()) return this
    val matches = if (query.isEmpty()) tracks else tracks.filter { it.title.contains(query, true) }
    return GroupedPage(
        rows = if (trackRows) matches.map(rowForTrack) else rows.filter { it.title.contains(query, true) },
        tracks = matches,
        albums = albums,
        genreName = genreName,
        album = album
    )
}
