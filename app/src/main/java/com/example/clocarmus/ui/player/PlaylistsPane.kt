package com.example.clocarmus.ui.player

import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import com.example.clocarmus.playback.shuffle.ShuffleCollection
import com.example.clocarmus.library.IndexedPlaylist
import com.example.clocarmus.library.PortablePlaylistEdit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import java.util.Locale

private fun playlistIcon(id: String) = when (id) {
    FAVORITES -> R.drawable.playlist_favorites
    RECENT_ADDED -> R.drawable.playlist_recent_added
    else -> R.drawable.playlist_recent_played
}

private data class PlaylistDetail(
    val rows: List<BrowserRow>, val tracks: List<TrackMenuEntry>,
    val portable: IndexedPlaylist? = null, val playableRows: IntArray = intArrayOf(),
    val trackIndex: Map<String, TrackMenuEntry>, val order: List<*>?
) {
    val hasPlayableTracks = tracks.any { it.available }

    fun playablePosition(id: String): Int? {
        val index = id.substringAfterLast(':').toIntOrNull() ?: return null
        if (rows.getOrNull(index)?.id != id) return null
        return playableRows.binarySearch(index).takeIf { it >= 0 }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistsPane(
    grid: PlayerGrid, playlistId: String?, library: PlaylistLibrary,
    tracksById: Map<String, TrackMenuEntry>, selectedTrackId: String?, playing: Boolean,
    inactivity: BrowsingReturnInactivity, onChange: (PlaylistLibrary) -> Unit,
    onReorder: (String, String, String) -> Unit, onBack: () -> Unit, onOpen: (String) -> Unit,
    onSelect: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit, onEditingChanged: (Boolean) -> Unit,
    portablePlaylists: List<IndexedPlaylist> = emptyList(), portableActions: PortablePlaylistActions? = null,
    onSelectOccurrence: (List<TrackMenuEntry>, Int, ShuffleCollection) -> Unit = { _, _, _ -> },
    onShuffleAll: ((List<TrackMenuEntry>, ShuffleCollection) -> Unit)? = null
) {
    val trackOptions = LocalTrackOptions.current
    val scroll = rememberLazyListState()
    val trackScroll = rememberLazyListState()
    ObserveBrowserScroll(if (playlistId == null) scroll else trackScroll, inactivity)
    var action by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var lastCompletion by rememberSaveable { mutableIntStateOf(trackOptions.completed) }
    LaunchedEffect(trackOptions.completed) {
        if (lastCompletion != trackOptions.completed) { action = null; lastCompletion = trackOptions.completed }
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    val homeNavigation = LocalPlayerHome.current
    DisposableEffect(homeNavigation) {
        val unregister = homeNavigation?.registerCancellation {
            action = null
            target = null
            draft = ""
            editing = false
        }
        onDispose { unregister?.invoke() }
    }
    val activeEditing = action != null || editing
    DisposableEffect(activeEditing) {
        onEditingChanged(activeEditing)
        if (activeEditing) inactivity.cancel()
        onDispose { onEditingChanged(false) }
    }
    val finishEditing = { editing = false }
    BackHandler(enabled = editing && !trackOptions.active, onBack = finishEditing)
    val custom = remember(playlistId, library.custom) {
        playlistId?.let { id -> library.custom.firstOrNull { it.id == id } }
    }
    val portable = remember(playlistId, portablePlaylists) {
        playlistId?.let { id -> portablePlaylists.firstOrNull { it.id == id } }
    }
    val title = builtInPlaylists[playlistId] ?: custom?.name ?: portable?.name.orEmpty()
    val order = if (playlistId in builtInPlaylists) playlistId?.let(library::trackOrderInput) else custom?.tracks
    val result = if (playlistId == null) null else rememberBrowserResults(tracksById, playlistId, order, portable, query = "") {
        if (portable == null) {
            val tracks = library.trackIds(playlistId).mapNotNull(tracksById::get)
            val rows = tracks.map { track -> trackBrowserRow(track).copy(dimmed = !track.available) }
            PlaylistDetail(rows, tracks, trackIndex = tracksById, order = order)
        } else {
            val ids = portable.trackIds
            val positions = IntArray(ids.size)
            var count = 0
            var needPaths = false
            ids.forEachIndexed { index, id ->
                val track = tracksById[id]
                if (track == null) needPaths = true
                if (portable.available && track?.available == true) positions[count++] = index
            }
            val paths = if (needPaths) portableActions?.paths?.invoke(portable) else null
            val playableRows = if (count == positions.size) positions else positions.copyOf(count)
            val eligible = object : AbstractList<TrackMenuEntry>() {
                override val size get() = playableRows.size
                override fun get(index: Int) = tracksById.getValue(ids[playableRows[index]]!!)
            }
            val rowPrefix = "${portable.id}:${portable.revision}:"
            val rows = object : AbstractList<BrowserRow>() {
                override val size get() = ids.size
                override fun get(index: Int): BrowserRow {
                    val rowId = "$rowPrefix$index"
                    val track = tracksById[ids[index]]
                    return if (portable.available && track?.available == true) {
                        trackBrowserRow(track).copy(id = rowId)
                    } else {
                        BrowserRow(rowId, track?.title ?: paths?.getOrNull(index) ?: "Unavailable", "Unavailable",
                            dimmed = true)
                    }
                }
            }
            PlaylistDetail(rows, eligible, portable, playableRows, tracksById, order)
        }
    }?.content
    val detail = result?.takeIf { it.portable == portable }
    val upToDate = detail?.let { it.trackIndex === tracksById && it.order === order } == true
    val shownTracks = detail?.tracks.orEmpty()
    if (playlistId == null) {
        val folders = portableActions?.folders.orEmpty()
        val overview = rememberBrowserResults(library.custom, portablePlaylists, query = "") {
            val rows = (library.custom.map { PlaylistListItem(it.id, it.name) } + portablePlaylists.map {
                PlaylistListItem(it.id, it.name, it)
            }).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            PlaylistOverview(rows, builtInPlaylists.values + rows.map { it.name })
        }?.content
        PlayerBackButton(grid, onBack)
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        Box(grid.touchTarget(842f, 103f, 88f).semantics { contentDescription = "Create playlist" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                inactivity.cancel(); target = null; draft = ""; action = "create"
            }, contentAlignment = Alignment.Center) {
            Image(painterResource(if (pressed) R.drawable.add_playlist_pressed else R.drawable.add_playlist), null, Modifier.size((73f * grid.scale).dp))
        }
        if (overview != null) {
            val density = LocalDensity.current
            val geometry = remember(overview.rows.size, density, grid.scale) {
                fun px(height: Float) = with(density) { (height * grid.scale).dp.roundToPx() }
                val heights = IntArray(builtInPlaylists.size + overview.rows.size.coerceAtLeast(1)) { px(105f) }
                heights[builtInPlaylists.size - 1] += 2 * px(50f) + px(2f)
                if (overview.rows.isEmpty()) heights[heights.lastIndex] = px(310f)
                BrowserListGeometry(heights, gap = 0)
            }
            LazyColumn(grid.place(53f, 293f, 827f, 735f), state = scroll) {
                builtInPlaylists.forEach { (id, name) ->
                    item(key = id) {
                        Row(Modifier.fillMaxWidth().height((105f * grid.scale).dp)
                            .combinedClickable(role = Role.Button, onClick = { onOpen(id) },
                                onLongClick = if (id == FAVORITES && portableActions?.export != null) ({
                                    inactivity.cancel(); target = id; action = "playlist"
                                }) else null)
                            .padding(start = (31f * grid.scale).dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(playlistIcon(id)), null, Modifier.size((48f * grid.scale).dp))
                            Spacer(Modifier.width((29f * grid.scale).dp))
                            PlayerLabel(name, Modifier.weight(1f).fillMaxHeight(), 58f * grid.scale, alignment = Alignment.CenterStart)
                        }
                        if (id == RECENT_PLAYED) {
                            Spacer(Modifier.height((50f * grid.scale).dp))
                            Box(Modifier.padding(start = (31f * grid.scale).dp).fillMaxWidth()
                                .height((2f * grid.scale).dp).background(Color.White))
                            Spacer(Modifier.height((50f * grid.scale).dp))
                        }
                    }
                }
                if (overview.rows.isEmpty()) item {
                    PlayerLabel("Tap + to create a playlist", Modifier.fillMaxWidth().offset(x = (34f * grid.scale).dp)
                        .height((310f * grid.scale).dp), 46f * grid.scale, bold = true, color = Color(0xffaaaaaa))
                }
                items(overview.rows, key = { it.id }) { (id, name, file) ->
                    val status = file?.fileCaption(folders)
                    Column(Modifier.fillMaxWidth().height((105f * grid.scale).dp)
                        .combinedClickable(role = Role.Button, onClick = { onOpen(id) }, onLongClick = {
                            inactivity.cancel(); target = id; action = "playlist"
                        }).padding(start = (31f * grid.scale).dp), verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (status != null) PortablePlaylistIcon(grid)
                            PlayerLabel(name, Modifier.weight(1f).height(((if (status == null) 105f else 63f) * grid.scale).dp),
                                58f * grid.scale, alignment = Alignment.CenterStart, marquee = true)
                        }
                        status?.let {
                            PlayerLabel(it, Modifier.fillMaxWidth().height((35f * grid.scale).dp),
                                31f * grid.scale, alignment = Alignment.CenterStart, color = Color(0xffaaaaaa), marquee = true)
                        }
                    }
                }
            }
            val viewport = with(density) { (735f * grid.scale).dp.roundToPx() }
            BrowserScrollbar(grid, scroll, geometry, viewport, overview.titles, "playlists",
                top = 319f, showAlphabetIndicator = true)
        }
    } else {
        // File edits and rescans leave an already playing queue's membership intact.
        val source = ShuffleCollection(kind = if (portable != null) "snapshot" else "playlist", token = playlistId)
        val showShuffle = onShuffleAll != null && !editing && upToDate && detail?.hasPlayableTracks == true
        val writable = portable?.available == true && !portable.interruptedWrite && portableActions?.busy == false
        BrowserPane(grid, detail?.rows.orEmpty(), selectedTrackId, playing,
            trackScroll, "", {}, {}, {}, { if (editing) finishEditing() else onBack() }, { id ->
                if (portable == null) onSelect(id, shownTracks, source)
                else detail?.playablePosition(id)?.let { onSelectOccurrence(shownTracks, it, source) }
            },
            trackRows = true, showSearch = false, showHeading = false, emptyMessage = "", onLongClick =
                if (custom != null || portable != null || playlistId == FAVORITES) { id ->
                    inactivity.cancel(); target = id; action = "track"
                } else null,
            onDoneReordering = if (editing) finishEditing else null,
            onMove = { id, target ->
                if (portable == null) onReorder(playlistId, id, target)
                else if (writable) portableActions?.submit(PortablePlaylistEdit.Move(portable,
                    id.substringAfterLast(':').toInt(), target.substringAfterLast(':').toInt()))
            },
            listHeaderHeight = SHUFFLE_ALL_HEADER_HEIGHT,
            listHeader = if (showShuffle) ({ ShuffleAllButton(grid) { onShuffleAll?.invoke(shownTracks, source) } }) else null)
        if (portable != null) {
            AssetButton("Playlist options", R.drawable.drawer_app_drawer_menu, grid, 842f, 103f, 88f) {
                inactivity.cancel(); target = portable.id; action = "playlist"
            }
        }
        if (detail != null && detail.rows.isEmpty()) {
            val emptyColor = Color(0xffaaaaaa)
            if (playlistId == FAVORITES) Image(painterResource(R.drawable.playlist_favorites), null,
                grid.place(463f, 491f, 74f, 74f), colorFilter = ColorFilter.tint(emptyColor))
            PlayerLabel(when (playlistId) {
                FAVORITES -> "No Favorites yet"
                RECENT_ADDED, RECENT_PLAYED -> "Empty"
                else -> when {
                    portable?.available == false || (portable == null && custom == null) -> "Unavailable"
                    else -> "Empty playlist"
                }
            }, grid.place(60f, 570f, 880f, 96f), 46f * grid.scale, bold = true, color = emptyColor)
        }
    }
    // Shared playlist heading, positioned from the updated 011–017 references.
    Image(painterResource(R.drawable.menu_playlists), null, grid.place(338f, 180f, 59f, 59f))
    PlayerLabel("PLAYLISTS", grid.place(434f, 181f, 380f, 54f), 40f * grid.scale, bold = true, alignment = Alignment.CenterStart)
    if (playlistId != null) Row(grid.place(60f, 242f, if (shownTracks.isEmpty()) 880f else 850f, 52f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (playlistId in builtInPlaylists) {
            Image(painterResource(playlistIcon(playlistId)), null, Modifier.size((34f * grid.scale).dp))
            Spacer(Modifier.width((24f * grid.scale).dp))
        }
        if (portable != null) PortablePlaylistIcon(grid)
        val label = if (portable?.available == false) "$title · Unavailable" else title
        PlayerLabel(label.uppercase(Locale.ROOT), Modifier.widthIn(max = (760f * grid.scale).dp).height((52f * grid.scale).dp),
            40f * grid.scale, bold = true, marquee = true)
    }
    val playlistTarget = target.takeIf { action != null && action != "track" }
    val targetPlaylist = remember(playlistTarget, library.custom) {
        playlistTarget?.let { id -> library.custom.firstOrNull { it.id == id } }
    }
    val targetPortable = remember(playlistTarget, portablePlaylists) {
        playlistTarget?.let { id -> portablePlaylists.firstOrNull { it.id == id } }
    }
    val targetIndex = target?.substringAfterLast(':')?.toIntOrNull()
    val targetRow = when {
        action != "track" -> null
        portable == null -> detail?.rows?.firstOrNull { it.id == target }
        else -> targetIndex?.let { detail?.rows?.getOrNull(it) }?.takeIf { it.id == target }
    }
    when (if (trackOptions.active || lastCompletion != trackOptions.completed) null else action) {
        "create", "rename" -> {
            PlaylistNamePrompt(library, draft, { draft = it }, { action = null }, {
                onChange(if (action == "create") library.create(draft) else library.rename(target.orEmpty(), draft))
                action = null
            }, renamingId = if (action == "rename") target else null)
        }
        "playlist" -> {
            val name = targetPortable?.name ?: targetPlaylist?.name ?: builtInPlaylists[target].orEmpty()
            val id = target
            val export = portableActions?.export
            AlertDialog(onDismissRequest = { action = null }, title = { Text(name) },
                text = { Column {
                    if (targetPlaylist != null) {
                        TextButton(onClick = { draft = targetPlaylist.name; action = "rename" }) { Text("Rename") }
                    }
                    if (targetPortable?.canExport == false) {
                        Text("The playlist must be read before it can be exported.")
                    } else if (id != null && export != null &&
                        (targetPlaylist != null || targetPortable != null || id == FAVORITES)) {
                        TextButton(enabled = !portableActions.busy, onClick = {
                            action = null
                            export(id, name)
                        }) { Text("Export playlist") }
                    }
                    if (targetPlaylist != null) {
                        TextButton(onClick = { action = "delete" }) { Text("Remove") }
                    }
                    if (targetPortable != null) {
                        val enabled = targetPortable.available && portableActions?.busy == false
                        if (!targetPortable.available) Text("Unavailable")
                        if (targetPortable.interruptedWrite) {
                            Text("A playlist save was interrupted.")
                            TextButton(enabled = enabled, onClick = { action = "restoreFile" }) { Text("Restore previous contents") }
                        } else TextButton(enabled = enabled, onClick = { action = "deleteFile" }) { Text("Delete") }
                    }
                } }, confirmButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
        }
        "deleteFile", "restoreFile" -> if (targetPortable != null) {
            val deleting = action == "deleteFile"
            val verb = if (deleting) "Delete" else "Restore"
            AlertDialog(onDismissRequest = { action = null },
                title = { Text("$verb ‘${targetPortable.filename}’?") },
                text = {
                    val location = targetPortable.fileLocation(portableActions?.folders.orEmpty())
                    Text(if (deleting) "$location\n\nYour music files stay in their current folders."
                        else "This replaces the interrupted save with the previous playlist contents.")
                },
                confirmButton = { TextButton(enabled = targetPortable.available && portableActions?.busy == false, onClick = {
                    portableActions?.submit(if (deleting) PortablePlaylistEdit.Delete(targetPortable)
                        else PortablePlaylistEdit.Restore(targetPortable))
                    action = null
                }) { Text(verb) } },
                dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
        }
        "delete" -> AlertDialog(onDismissRequest = { action = null }, title = { Text("Remove ‘${targetPlaylist?.name.orEmpty()}’?") },
            confirmButton = { TextButton(onClick = { onChange(library.delete(target.orEmpty())); action = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
        "track" -> AlertDialog(onDismissRequest = { action = null }, title = { Text(targetRow?.title.orEmpty()) },
            text = { Column {
                if (portable == null || target?.let { detail?.playablePosition(it) } != null) {
                    TextButton(onClick = { targetRow?.trackId?.let(trackOptions.open) }) { Text("Track options") }
                }
                val editable = portable == null || (portable.available && !portable.interruptedWrite && portableActions?.busy == false)
                TextButton(enabled = editable && targetRow != null, onClick = {
                    if (portable == null) onChange(library.remove(playlistId.orEmpty(), target.orEmpty()))
                    else if (targetIndex != null) portableActions?.submit(PortablePlaylistEdit.Remove(portable, targetIndex))
                    action = null
                }) { Text(if (playlistId == FAVORITES) "Remove from Favorites" else "Remove from playlist") }
                if (custom != null || portable != null) TextButton(enabled = editable, onClick = {
                    action = null; editing = true
                }) { Text("Reorder") }
            } }, confirmButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
    }
}

private class PlaylistOverview(val rows: List<PlaylistListItem>, val titles: List<String>)
private data class PlaylistListItem(val id: String, val name: String, val file: IndexedPlaylist? = null)

@Composable
internal fun PortablePlaylistIcon(grid: PlayerGrid) {
    Image(painterResource(R.drawable.playlist_file), "Playlist file",
        Modifier.size((34f * grid.scale).dp))
    Spacer(Modifier.width((18f * grid.scale).dp))
}
