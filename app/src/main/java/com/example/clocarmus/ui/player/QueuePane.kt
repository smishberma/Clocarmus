package com.example.clocarmus.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R

/** Drag state is only a preview. Commit against the original identities, never an old queue snapshot. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QueuePane(grid: PlayerGrid, queue: TrackQueue, tracks: List<TrackMenuEntry>, playing: Boolean, shuffle: Boolean,
    scroll: LazyListState, inactivity: BrowsingReturnInactivity, interactive: Boolean,
    onBack: () -> Unit, onSelect: (String) -> Unit, onOptions: (QueueOccurrence) -> Unit,
    onReorder: (List<String>, String, Int) -> Unit) {
    PlayerBackButton(grid, onBack)
    BrowserHeading(grid, "QUEUE", R.drawable.player_queue_button, centerUnderVolume = true)
    val density = LocalDensity.current
    val rowPx = with(density) { ((126f * grid.scale).dp.roundToPx() + (14f * grid.scale).dp.roundToPx()).toFloat() }
    val viewportPx = with(density) { (726f * grid.scale).dp.toPx() }
    val ids = remember(queue.entries) { queue.entries.map { it.id } }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    ReorderableTrackList(
        grid.place(53f, 277f, 827f, 726f), grid, queue.entries, ids, scroll, interactive,
        trailingGap = true, onMove = onReorder,
        inactivity = inactivity,
        scrollbar = { shown, enabled ->
            QueueScrollbar(grid, scroll, rowPx, viewportPx, object : AbstractList<String>() {
                override val size get() = shown.size
                override fun get(index: Int) = tracksById[shown[index].trackId]?.title.orEmpty()
            }, showAlphabetIndicator = !shuffle, enabled = enabled)
        }
    ) { occurrence, lifted, rowInteractive, moveBy ->
        val track = tracksById[occurrence.trackId]
        val current = queue.currentId == occurrence.id
        val color = if (current) Color.Black else Color.White
        Box(Modifier.fillMaxWidth().height((126f * grid.scale).dp)
            .clip(RoundedCornerShape((36f * grid.scale).dp))
            .background(if (current) Color.White else if (lifted) Color(0xff333333) else Color.Transparent)
            .semantics(mergeDescendants = true) { selected = current; if (current) stateDescription = if (playing) "Playing" else "Paused" }
            .combinedClickable(enabled = rowInteractive, onClick = { onSelect(occurrence.id) },
                onLongClickLabel = "Track options", onLongClick = { onOptions(occurrence) })) {
            TrackReorderHandle(grid, track?.title ?: "unavailable track", color, rowInteractive, moveBy)
            Column(Modifier.fillMaxSize().padding(start = (130f * grid.scale).dp, end = (100f * grid.scale).dp)) {
                PlayerLabel(track?.title ?: "Track unavailable", Modifier.fillMaxWidth().height((76f * grid.scale).dp),
                    58f * grid.scale, alignment = Alignment.CenterStart, color = color, marquee = true)
                PlayerLabel(track?.let { "${it.artist} - ${it.album}" } ?: "File unavailable",
                    Modifier.fillMaxWidth().height((42f * grid.scale).dp), 34f * grid.scale,
                    alignment = Alignment.CenterStart, color = color, marquee = true)
            }
            if (current) Image(painterResource(if (playing) R.drawable.track_play_indicator else R.drawable.player_pause), null,
                Modifier.align(Alignment.CenterEnd).padding(end = (42f * grid.scale).dp).size((48f * grid.scale).dp),
                colorFilter = ColorFilter.tint(Color.Black))
        }
    }
    if (queue.entries.isEmpty()) PlayerLabel("Queue is empty", grid.place(83f, 312f, 760f, 88f), 46f * grid.scale, alignment = Alignment.CenterStart)
}
