package com.example.clocarmus.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.library.LibraryRecord
import com.example.clocarmus.playback.PodcastHistory
import com.example.clocarmus.playback.PodcastStatus
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class PodcastTab(val title: String, val status: PodcastStatus?) {
    All("All", null), InProgress("In-progress", PodcastStatus.InProgress),
    Unplayed("Unplayed", PodcastStatus.Unplayed), Finished("Finished", PodcastStatus.Finished)
}

internal val podcastEpisodeOrder = compareByDescending<LibraryRecord> { it.modified }
    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.track.title }.thenBy { it.id }

@Composable
internal fun PodcastOnboarding(grid: PlayerGrid, onClose: () -> Unit, onChoose: () -> Unit) {
    PlayerBackButton(grid, onClose)
    Image(painterResource(R.drawable.podcast_icon), null, grid.place(435f, 268f, 130f, 155f))
    PlayerLabel("Podcast mode lets you\nplay your downloaded podcast audio files\nin a dedicated podcast interface.",
        grid.place(75f, 450f, 850f, 190f), 39f * grid.scale, maxLines = 3)
    PodcastArtworkButton("Select directory", R.drawable.podcast_select_directory_button,
        grid.place(275f, 702f, 450f, 110f), onChoose)
}

@Composable
internal fun PodcastModeMenu(
    grid: PlayerGrid, pillCenterY: Float, shortcut: SettingsShortcut,
    onClose: () -> Unit, onPlaylists: () -> Unit, onExit: () -> Unit
) {
    PlayerBackButton(grid, onClose)
    PodcastPill(grid, pillCenterY)
    SettingsShortcutButton(grid, shortcut)
    val owner = LocalContext.current.applicationContext as ClocarmusApplication
    val changeDirectory = rememberPodcastDirectoryPicker {}
    if (shortcut.open) {
        val actionHeight = 108f
        val actionGap = 18f
        Column(
            grid.place(47f, 277f, 864f, 2 * actionHeight + actionGap)
                .onGloballyPositioned { shortcut.actionBounds = it.boundsInRoot() },
            verticalArrangement = Arrangement.spacedBy((actionGap * grid.scale).dp)
        ) {
            SettingsAction("Rescan now", grid.scale, icon = R.drawable.settings_rescan_now_icon,
                height = actionHeight, enabled = owner.podcastDirectory != null,
                backgroundAlpha = SETTINGS_BUTTON_BACKGROUND_ALPHA) {
                shortcut.open = false
                owner.podcastLibrary.refresh()
            }
            SettingsAction("Change podcasts directory", grid.scale, icon = R.drawable.folder_folder_icon,
                height = actionHeight, backgroundAlpha = SETTINGS_BUTTON_BACKGROUND_ALPHA) {
                shortcut.open = false
                changeDirectory()
            }
        }
    } else {
        PodcastMenuAction(grid, "Playlists", "PLAYLISTS", R.drawable.menu_playlists, 342f, onPlaylists)
        PodcastMenuAction(grid, "Exit Podcast Mode", "EXIT\nPODCAST MODE", R.drawable.podcast_exit_icon, 673f, onExit,
            labelOffset = 31f)
    }
}

@Composable
private fun PodcastMenuAction(grid: PlayerGrid, label: String, caption: String, asset: Int, top: Float,
    action: () -> Unit, labelOffset: Float = 0f) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(grid.place(315f, top - 18f, 370f, 230f + labelOffset)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = action),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(asset), label, Modifier.size((145f * grid.scale).dp, (127f * grid.scale).dp),
            colorFilter = if (pressed) ColorFilter.tint(PlaybackControlPressedColor) else null)
        Spacer(Modifier.height((labelOffset * grid.scale).dp))
        PlayerLabel(caption, Modifier.fillMaxWidth().height((90f * grid.scale).dp), 31f * grid.scale, bold = true, maxLines = 2)
    }
}

@Composable
internal fun PodcastPill(grid: PlayerGrid, centerY: Float) {
    val height = 53f
    Image(painterResource(R.drawable.podcast_pill), "Podcast mode",
        grid.place(399f, centerY - height / 2, 202f, height))
}

@Composable
private fun PodcastArtworkButton(label: String, asset: Int, modifier: Modifier, onClick: () -> Unit) {
    Image(painterResource(asset), label, modifier.clickable(role = Role.Button, onClick = onClick),
        contentScale = ContentScale.Fit)
}

@Composable
private fun PodcastCloseButton(modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Image(painterResource(if (pressed) R.drawable.podcast_close_button_pressed else R.drawable.podcast_close_button),
        "Close", modifier.clip(RoundedCornerShape(percent = 50))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentScale = ContentScale.Fit)
}

@Composable
private fun PodcastPanel(grid: PlayerGrid, top: Float) {
    GradientPanelBackground(grid.place(57f, top, 886f, 1060f - top).clip(RoundedCornerShape((80f * grid.scale).dp)),
        contentScale = ContentScale.Crop)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PodcastBrowser(
    grid: PlayerGrid, records: List<LibraryRecord>, history: PodcastHistory, current: String?,
    position: () -> Float, playing: Boolean, active: Boolean, message: String, onClose: () -> Unit,
    onSelect: (String, List<String>) -> Unit, onMark: (String, Boolean) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(PodcastTab.All) }
    var options by rememberSaveable { mutableStateOf<String?>(null) }
    val sorted by produceState<List<LibraryRecord>?>(null, records) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { records.sortedWith(podcastEpisodeOrder) }
    }
    val episodes by remember(sorted, tab, history) {
        derivedStateOf {
            val ordered = sorted.orEmpty()
            if (tab.status == null) ordered else ordered.filter { history[it.id].status == tab.status }
        }
    }
    val scroll = rememberLazyListState()
    var revealCurrent by remember(active) { mutableStateOf(active) }
    LaunchedEffect(revealCurrent, sorted != null) {
        val ordered = sorted ?: return@LaunchedEffect
        if (revealCurrent) {
            tab = PodcastTab.All
            scroll.requestScrollToItem(ordered.indexOfFirst { it.id == current }.coerceAtLeast(0))
            revealCurrent = false
        }
    }
    PodcastCloseButton(grid.place(296f, 163f, 408f, 100f), onClose)
    PodcastPanel(grid, 294f)
    Row(grid.place(122f, 331f, 756f, 61f).clip(RoundedCornerShape(50)).background(Color.White)
        .padding((3f * grid.scale).dp).clip(RoundedCornerShape(50)).background(Color(0xff343b49)).selectableGroup()) {
        PodcastTab.entries.forEach { item ->
            PlayerLabel(item.title, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                .background(if (tab == item) Color.White else Color.Transparent)
                .selectable(tab == item, role = Role.Tab) {
                    if (tab != item) {
                        revealCurrent = false
                        tab = item
                        scroll.requestScrollToItem(0)
                    }
                },
                23f * grid.scale, color = if (tab == item) Color.Black else Color.White)
        }
    }
    val scale = grid.scale
    if (episodes.isEmpty()) {
        PlayerLabel(message, grid.place(95f, 400f, 810f, 595f), 32f * scale)
    } else {
        LazyColumn(grid.place(88f, 408f, 817f, 588f), state = scroll) {
            items(episodes, key = { it.id }) { record ->
                val listening = history[record.id]
                val selected = record.id == current
                val selectedPosition = if (selected && listening.status == PodcastStatus.InProgress) position() else listening.position
                val duration = record.track.durationSeconds ?: 0
                val progress = when {
                    listening.status == PodcastStatus.Finished -> 1f
                    duration > 0 -> (selectedPosition / duration).coerceIn(0f, 1f)
                    else -> 0f
                }
                val textColor = if (selected) Color(0xff131736) else Color.White
                Row(Modifier.fillMaxWidth().height((139f * scale).dp).clip(RoundedCornerShape((42f * scale).dp))
                    .background(if (selected) Color.White else Color.Transparent)
                    .combinedClickable(enabled = record.track.available, onClick = { onSelect(record.id, episodes.map { it.id }) },
                        onLongClick = { options = record.id }).padding(horizontal = (23f * scale).dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    PodcastProgress(listening.status, progress, textColor, Modifier.size((88f * scale).dp))
                    Spacer(Modifier.width((24f * scale).dp))
                    Column(Modifier.weight(1f)) {
                        val date = remember(record.modified) {
                            if (record.modified > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(record.modified))
                            else "Unknown date"
                        }
                        PlayerLabel("$date · ${if (duration > 0) podcastTime(duration) else "--:--"}",
                            Modifier.fillMaxWidth().height((34f * scale).dp), 23f * scale,
                            Alignment.CenterStart, color = textColor)
                        PlayerLabel(record.track.title, Modifier.fillMaxWidth().height((43f * scale).dp), 34f * scale,
                            Alignment.CenterStart, color = textColor, marquee = true)
                        PlayerLabel(record.track.artist, Modifier.fillMaxWidth().height((31f * scale).dp), 24f * scale,
                            Alignment.CenterStart, color = textColor, marquee = true)
                    }
                    if (selected) PlayerLabel(if (playing) "▶" else "Ⅱ", Modifier.width((55f * scale).dp),
                        34f * scale, color = textColor)
                }
            }
        }
        val rowHeight = with(LocalDensity.current) { (139f * scale).dp.roundToPx() }
        val viewport = with(LocalDensity.current) { (588f * scale).dp.roundToPx() }
        val geometry = remember(episodes.size, rowHeight) { BrowserListGeometry(IntArray(episodes.size) { rowHeight }, 0) }
        BrowserScrollbar(grid, scroll, geometry, viewport, emptyList(), "podcast episodes",
            top = 408f, height = 588f, centerX = 922f, showAlphabetIndicator = false)
    }
    options?.let { id ->
        val episode = records.firstOrNull { it.id == id }
        if (episode != null) AlertDialog(onDismissRequest = { options = null }, title = { Text(episode.track.title) },
            text = { Column {
                TextButton(onClick = { onMark(id, true); options = null }) { Text("Mark as played") }
                TextButton(onClick = { onMark(id, false); options = null }) { Text("Mark as unplayed") }
            } }, confirmButton = { TextButton(onClick = { options = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PodcastProgress(status: PodcastStatus, progress: Float, color: Color, modifier: Modifier) {
    val asset = when (status) {
        PodcastStatus.Unplayed -> R.drawable.podcast_unplayed_episode
        PodcastStatus.InProgress -> R.drawable.podcast_inprogress_episode
        PodcastStatus.Finished -> R.drawable.podcast_finished_episode
    }
    val statusLabel = when (status) {
        PodcastStatus.Unplayed -> "Unplayed"
        PodcastStatus.InProgress -> "In-progress"
        PodcastStatus.Finished -> "Finished"
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(painterResource(asset), statusLabel, Modifier.fillMaxSize(),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color))
        if (status == PodcastStatus.InProgress) Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * .083f
            val inset = stroke / 2
            drawArc(color, -90f, progress * 360f, false, Offset(inset, inset),
                Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
internal fun PodcastTimestamps(
    grid: PlayerGrid, track: TrackMenuEntry?, history: PodcastHistory, position: () -> Float,
    onSeek: (Float) -> Unit, onClose: () -> Unit, inactivity: BrowsingReturnInactivity,
    onConfirming: (Boolean) -> Unit
) {
    val times = history[track?.id].timestamps
    var delete by rememberSaveable(track?.id) { mutableStateOf<Int?>(null) }
    val scroll = rememberLazyListState()
    ObserveBrowserScroll(scroll, inactivity)
    DisposableEffect(delete != null) {
        onConfirming(delete != null)
        onDispose { onConfirming(false) }
    }
    PodcastArtworkButton("New Timestamp", R.drawable.podcast_new_timestamp_button,
        grid.place(63f, 163f, 416f, 109f)) {
        inactivity.interaction()
        history.update(track?.id) { it.addTimestamp(position().toInt().coerceAtLeast(0)) }
    }
    PodcastCloseButton(grid.place(521f, 163f, 416f, 109f), onClose)
    PodcastPanel(grid, 294f)
    PlayerLabel(track?.title.orEmpty(), grid.place(125f, 322f, 750f, 48f), 33f * grid.scale, marquee = true)
    PlayerLabel(track?.artist.orEmpty(), grid.place(125f, 365f, 750f, 35f), 26f * grid.scale, marquee = true)
    if (times.isEmpty()) PlayerLabel("Empty", grid.place(120f, 410f, 760f, 585f), 32f * grid.scale)
    else {
        LazyColumn(grid.place(126f, 432f, 744f, 564f), state = scroll) {
            items(times, key = { it }) { seconds ->
                Row(Modifier.fillMaxWidth().height((112f * grid.scale).dp), verticalAlignment = Alignment.CenterVertically) {
                    val time = podcastTime(seconds)
                    PlayerLabel(time, Modifier.weight(1f).fillMaxHeight().clickable {
                        inactivity.interaction()
                        onSeek(seconds.toFloat())
                    }, 48f * grid.scale, Alignment.CenterStart)
                    PodcastArtworkButton("Remove timestamp $time", R.drawable.podcast_remove_timestamp_icon,
                        Modifier.size((70f * grid.scale).dp)) { delete = seconds }
                }
            }
        }
        val rowHeight = with(LocalDensity.current) { (112f * grid.scale).dp.roundToPx() }
        val viewport = with(LocalDensity.current) { (564f * grid.scale).dp.roundToPx() }
        val geometry = remember(times.size, rowHeight) { BrowserListGeometry(IntArray(times.size) { rowHeight }, 0) }
        BrowserScrollbar(grid, scroll, geometry, viewport, emptyList(), "timestamps",
            top = 432f, height = 564f, centerX = 922f, showAlphabetIndicator = false)
    }
    delete?.let { seconds ->
        AlertDialog(onDismissRequest = { delete = null }, title = { Text("Remove timestamp?") },
            text = { Text(podcastTime(seconds)) },
            confirmButton = { TextButton(onClick = {
                history.update(track?.id) { it.copy(timestamps = it.timestamps - seconds) }
                delete = null
            }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } })
    }
}

internal fun podcastTime(seconds: Int): String =
    String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
