package com.example.clocarmus.ui.player

import com.example.clocarmus.playback.shuffle.ShuffleCollection
import com.example.clocarmus.library.PortablePlaylist
import com.example.clocarmus.library.PortablePlaylistEdit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
    val portable: PortablePlaylist? = null, val playablePositions: Map<String, Int> = emptyMap(),
    val trackIndex: Map<String, TrackMenuEntry>, val order: List<*>?
) {
    val hasPlayableTracks = tracks.any { it.available }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistsPane(
    grid: PlayerGrid, playlistId: String?, library: PlaylistLibrary,
    tracksById: Map<String, TrackMenuEntry>, selectedTrackId: String?, playing: Boolean,
    inactivity: BrowsingReturnInactivity, onChange: (PlaylistLibrary) -> Unit,
    onReorder: (String, String, String) -> Unit, onBack: () -> Unit, onOpen: (String) -> Unit,
    onSelect: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit, onEditingChanged: (Boolean) -> Unit,
    portablePlaylists: List<PortablePlaylist> = emptyList(), portableActions: PortablePlaylistActions? = null,
    onSelectOccurrence: (List<TrackMenuEntry>, Int, ShuffleCollection) -> Unit = { _, _, _ -> },
    onShuffleAll: ((List<TrackMenuEntry>, ShuffleCollection) -> Unit)? = null
) {
    val trackOptions = LocalTrackOptions.current
    val scroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val trackScroll = rememberLazyListState()
    if (playlistId == null) ObserveBrowserScroll(scroll, inactivity) else ObserveBrowserScroll(trackScroll, inactivity)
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
    val custom = library.custom.firstOrNull { it.id == playlistId }
    val portable = portablePlaylists.firstOrNull { it.id == playlistId }
    val title = builtInPlaylists[playlistId] ?: custom?.name ?: portable?.name.orEmpty()
    val order = playlistId?.let(library::trackOrderInput)
    val result = if (playlistId == null) null else rememberBrowserResults(tracksById, playlistId, order, portable, query = "") {
        if (portable == null) {
            val tracks = library.trackIds(playlistId).mapNotNull(tracksById::get)
            PlaylistDetail(tracks.map(::trackBrowserRow), tracks, trackIndex = tracksById, order = order)
        } else {
            val playablePositions = mutableMapOf<String, Int>()
            val eligible = mutableListOf<TrackMenuEntry>()
            val rowPrefix = "${portable.id}:${portable.document.hashCode()}:"
            val rows = portable.document.paths.mapIndexed { index, path ->
                val rowId = "$rowPrefix$index"
                val track = portable.trackIds.getOrNull(index)?.let(tracksById::get)
                if (portable.available && track?.available == true) {
                    playablePositions[rowId] = eligible.size
                    eligible += track
                    trackBrowserRow(track).copy(id = rowId)
                } else {
                    BrowserRow(rowId, track?.title ?: path, "Unavailable")
                }
            }
            PlaylistDetail(rows, eligible, portable, playablePositions, tracksById, order)
        }
    }?.content
    val detail = result?.takeIf { it.portable == portable }
    val upToDate = detail?.let { it.trackIndex === tracksById && it.order === order } == true
    val shownTracks = detail?.tracks.orEmpty()
    if (playlistId == null) {
        val folders = portableActions?.folders.orEmpty()
        val items = remember(library.custom, portablePlaylists, folders) {
            (library.custom.map { PlaylistListItem(it.id, it.name) } + portablePlaylists.map {
                val location = it.fileLocation(folders)
                val caption = if (it.available) location else "Unavailable · $location"
                PlaylistListItem(it.id, it.name, caption)
            }).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
        val titles = remember(items) { builtInPlaylists.values + items.map { it.name } }
        PlayerBackButton(grid, onBack)
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        Box(grid.touchTarget(842f, 103f, 88f).semantics { contentDescription = "Create playlist" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                inactivity.cancel(); target = null; draft = ""; action = "create"
            }, contentAlignment = Alignment.Center) {
            Image(painterResource(if (pressed) R.drawable.add_playlist_pressed else R.drawable.add_playlist), null, Modifier.size((73f * grid.scale).dp))
        }
        Column(grid.place(53f, 293f, 827f, 735f).verticalScroll(scroll)) {
            builtInPlaylists.forEach { (id, name) ->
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
            }
            Spacer(Modifier.height((50f * grid.scale).dp))
            Box(Modifier.padding(start = (31f * grid.scale).dp).fillMaxWidth().height((2f * grid.scale).dp).background(Color.White))
            Spacer(Modifier.height((50f * grid.scale).dp))
            if (items.isEmpty()) PlayerLabel("Tap + to create a playlist",
                Modifier.fillMaxWidth().offset(x = (34f * grid.scale).dp).height((310f * grid.scale).dp), 46f * grid.scale, bold = true, color = Color(0xffaaaaaa))
            items.forEach { (id, name, status) ->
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
        TrackScrollbar(grid, scroll, titles, "playlists", top = 319f)
    } else {
        // File edits and rescans leave an already playing queue's membership intact.
        val source = ShuffleCollection(kind = if (portable != null) "snapshot" else "playlist", token = playlistId)
        val showShuffle = onShuffleAll != null && !editing && upToDate && detail?.hasPlayableTracks == true
        val writable = portable?.available == true && !portable.interruptedWrite && portableActions?.busy == false
        BrowserPane(grid, detail?.rows.orEmpty(), selectedTrackId, playing,
            trackScroll, "", {}, {}, {}, { if (editing) finishEditing() else onBack() }, { id ->
                if (portable == null) onSelect(id, shownTracks, source)
                else detail?.playablePositions?.get(id)?.let { onSelectOccurrence(shownTracks, it, source) }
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
    val targetPlaylist = library.custom.firstOrNull { it.id == target }
    val targetPortable = portablePlaylists.firstOrNull { it.id == target }
    val targetRow = if (action == "track") detail?.rows?.firstOrNull { it.id == target } else null
    val targetIndex = target?.substringAfterLast(':')?.toIntOrNull()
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
                    if (id != null && export != null &&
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
                if (portable == null || target in detail?.playablePositions.orEmpty()) {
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

private data class PlaylistListItem(val id: String, val name: String, val caption: String? = null)

@Composable
internal fun PortablePlaylistIcon(grid: PlayerGrid) {
    Image(painterResource(R.drawable.playlist_file), "Playlist file",
        Modifier.size((34f * grid.scale).dp))
    Spacer(Modifier.width((18f * grid.scale).dp))
}
