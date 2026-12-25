package com.example.clocarmus.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.clocarmus.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalLibraryTracks = staticCompositionLocalOf { demoLibraryTracks }

/** Fixed demo data for exercising scrolling before the offline library is connected. */
internal val demoTrackTitles = listOf(
    "Amber", "Anchor", "Blossom", "Canyon", "Drift", "Ember", "Fern", "Glimmer",
    "Harbor", "Iris", "Juniper", "Kite", "Lantern", "Meadow", "Nectar", "Oasis",
    "Pebble", "Quartz", "Ripple", "Saffron", "Summit", "Thistle", "Umbra", "Velvet",
    "Willow", "Xenon", "Yonder", "Zenith"
)

internal data class TrackMenuEntry(
    val title: String, val artist: String, val album: String, val year: String? = null,
    val id: String = title, val available: Boolean = true,
    val albumArtist: String? = null, val discNumber: Int? = null,
    val trackNumber: Int? = null, val durationSeconds: Int? = null,
    val genres: List<String> = emptyList(),
    val tags: TrackTags? = null, val artworkPath: String? = null
) : java.io.Serializable

// Placeholder metadata matches the visual fixture until the library supplies real tags.
internal val marqueeDemoTrack = TrackMenuEntry(
    title = "Departing From a Station That Was Demolished Before It Was Ever Built",
    artist = "Bartholomew Quillfeather-Ashworth & The Interdimensional Orchestra",
    album = "The Unabridged and Occasionally Contradictory Chronicles of Seventeen Thousand Midnight Trains",
    year = "2026", id = "demo:long-metadata", trackNumber = 1, durationSeconds = 225,
    tags = TrackTags(
        artists = listOf("Bartholomew Quillfeather-Ashworth & The Interdimensional Orchestra", "AC/DC"),
        album = "The Unabridged and Occasionally Contradictory Chronicles of Seventeen Thousand Midnight Trains",
        releaseDate = "2026-06-15", trackNumber = "1/12",
        composer = "Bartholomew Quillfeather-Ashworth")
)
internal val demoTracks = (demoTrackTitles.map { TrackMenuEntry(it, "Artist", "Album", "Year", tags = if (it == "Amber")
        TrackTags(artists = listOf("The Push Stars"), album = "Paint The Town", releaseDate = "2004-06-15", trackNumber = "3/12")
        else TrackTags()) } + marqueeDemoTrack)
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

// Both gestures and accessibility use the same clamped mapping, including both endpoints.
internal fun fastScrollFraction(pillTop: Float, travel: Float): Float =
    if (travel > 0f) (pillTop / travel).coerceIn(0f, 1f) else 0f

internal fun fastScrollLetter(titles: List<String>, fraction: Float): String =
    titles.getOrNull(((titles.size - 1).coerceAtLeast(0) * fraction.coerceIn(0f, 1f)).roundToInt())
        ?.firstOrNull()?.uppercaseChar()?.toString().orEmpty()

internal data class BrowserRow(val id: String, val title: String, val subtitle: String, val rowIcon: Int? = null, val audio: Boolean = false)

/** Keep displayed results and playback search scope together during background filtering. */
internal class TrackBrowserResults(
    val tracks: List<TrackMenuEntry>,
    val query: String,
    private val sourceTracks: List<TrackMenuEntry>
) {
    val firstPlayableId = tracks.firstOrNull { it.available }?.id
    val trackIds = object : AbstractList<String>() {
        override val size get() = tracks.size
        override fun get(index: Int) = tracks[index].id
    }

    fun canShuffle(requestedQuery: String, currentSource: List<TrackMenuEntry>): Boolean =
        firstPlayableId != null && query == requestedQuery && sourceTracks === currentSource

    fun search(query: String): TrackBrowserResults =
        TrackBrowserResults(tracks.filter { it.title.contains(query, ignoreCase = true) }, query, sourceTracks)
}

@Composable
internal fun TrackMenuPane(
    grid: PlayerGrid, tracks: List<TrackMenuEntry>, selectedId: String?, playing: Boolean,
    scroll: LazyListState, query: String, onQuery: (String) -> Unit,
    onSearchVisibilityChanged: (Boolean) -> Unit, onSearchEdited: () -> Unit,
    onBack: () -> Unit, onSelect: (String) -> Unit, artist: String? = null, emptyMessage: String = "No matching tracks",
    onShuffleAll: (() -> Unit)? = null
) = BrowserPane(grid, remember(tracks) { object : AbstractList<BrowserRow>() {
    override val size get() = tracks.size
    override fun get(index: Int) = tracks[index].let { BrowserRow(it.id, it.title, "${it.artist} - ${it.album}") }
} },
    selectedId, playing, scroll, query, onQuery, onSearchVisibilityChanged, onSearchEdited,
    onBack, onSelect, subtitle = artist?.uppercase(java.util.Locale.ROOT), trackRows = true, emptyMessage = emptyMessage,
    listTop = if (onShuffleAll == null) 293f else 282f,
    scrollbarTop = if (onShuffleAll == null) null else 282f,
    listHeaderHeight = 128f, listHeader = onShuffleAll?.let { shuffleAll ->
        {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val artwork = if (pressed) R.drawable.track_shuffle_all_button_pressed else R.drawable.track_shuffle_all_button
            Image(painterResource(artwork), "Shuffle all",
                Modifier.offset(x = (150f * grid.scale).dp).size((594f * grid.scale).dp, (98f * grid.scale).dp)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = shuffleAll),
                contentScale = ContentScale.FillBounds)
        }
    })

internal const val SEARCH_ICON_SCALE = 0.66f
private const val BROWSER_SEARCH_TARGET_SIZE = 87f
internal const val BROWSER_SEARCH_ICON_SIZE = BROWSER_SEARCH_TARGET_SIZE * SEARCH_ICON_SCALE

@Composable
internal fun BrowserSearchButton(grid: PlayerGrid, label: String, onClick: () -> Unit) {
    Box(grid.touchTarget(HEADER_ACTION_CENTER_X, VOLUME_SLIDER_CENTER_Y, BROWSER_SEARCH_TARGET_SIZE)
        .semantics { contentDescription = label }
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.track_search), null,
            Modifier.size((BROWSER_SEARCH_ICON_SIZE * grid.scale).dp), contentScale = ContentScale.Fit)
    }
}

private const val BROWSER_ACTION_PILL_HEIGHT = 80f
private const val BROWSER_ACTION_PILL_SUBTITLE_TOP = 312f
// At the 720px reference display height, 17 grid units round to 10px per side.
private const val DONE_PILL_WIDTH = 264f
private val InvertedPillIconColors = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -1f, 0f, 0f, 0f, 255f,
    0f, -1f, 0f, 0f, 255f,
    0f, 0f, -1f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f
)))

@Composable
private fun BrowserActionPill(grid: PlayerGrid, top: Float, label: String, onClick: () -> Unit,
    width: Float = 298f,
    icon: @Composable (Modifier, Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        grid.place(500f - width / 2f, top, width, BROWSER_ACTION_PILL_HEIGHT)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (pressed) Color.White else Color(0xff494949))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon(Modifier.size((28f * grid.scale).dp), pressed)
        Spacer(Modifier.width((24f * grid.scale).dp))
        PlayerLabel(label, Modifier, 30f * grid.scale, color = if (pressed) Color.Black else Color.White)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowserPane(
    grid: PlayerGrid,
    rows: List<BrowserRow>,
    selectedId: String?,
    playing: Boolean,
    scroll: LazyListState,
    query: String,
    onQuery: (String) -> Unit,
    onSearchVisibilityChanged: (Boolean) -> Unit,
    onSearchEdited: () -> Unit,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    heading: String = "ALL TRACKS",
    subtitle: String? = null,
    icon: Int = R.drawable.menu_all_tracks,
    searchName: String = "tracks",
    showPlayback: Boolean = true,
    searchInitiallyOpen: Boolean = false,
    showSearch: Boolean = true,
    showHeading: Boolean = true,
    emptyMessage: String = "No matching $searchName",
    onLongClick: ((String) -> Unit)? = null,
    trackRows: Boolean = false,
    onDoneReordering: (() -> Unit)? = null,
    onMove: (String, String) -> Unit = { _, _ -> },
    showScrollbar: Boolean = true,
    proportionalScrollbar: Boolean = false,
    folderRows: Boolean = false,
    folderTextInset: Float = 130f,
    folderRowGap: Float = 42f,
    scrollbarTop: Float? = null,
    listTop: Float = if (showSearch) 293f else 303f,
    cancelSearchTop: Float = if (subtitle == null) 244f else BROWSER_ACTION_PILL_SUBTITLE_TOP,
    listHeaderHeight: Float = 0f,
    listHeader: (@Composable () -> Unit)? = null
) {
    val trackOptions = LocalTrackOptions.current
    val titles = remember(rows) { object : AbstractList<String>() {
        override val size get() = rows.size
        override fun get(index: Int) = rows[index].title
    } }
    var searching by remember { mutableStateOf(searchInitiallyOpen) }
    var draft by remember { mutableStateOf(query) }
    fun showAll() {
        onSearchEdited()
        onQuery("")
        searching = false
    }
    val searchApplied = showSearch && query.isNotBlank()
    val reordering = onDoneReordering != null
    val actionPillTop = when {
        reordering -> BROWSER_ACTION_PILL_SUBTITLE_TOP
        searchApplied -> cancelSearchTop
        else -> null
    }
    val listOffset = if (actionPillTop == null) 0f else
        (actionPillTop + BROWSER_ACTION_PILL_HEIGHT + 14f - listTop).coerceAtLeast(0f)
    val listHeight = 700f - listOffset
    DisposableEffect(searching) {
        onSearchVisibilityChanged(searching)
        onDispose { onSearchVisibilityChanged(false) }
    }
    PlayerBackButton(grid, onBack)
    if (showHeading) BrowserHeading(grid, heading, icon, subtitle)
    if (showSearch) BrowserSearchButton(grid, "Search $searchName") {
        draft = query
        searching = true
    }
    if (actionPillTop != null) {
        if (onDoneReordering != null) {
            BrowserActionPill(grid, actionPillTop, "Done", onDoneReordering, width = DONE_PILL_WIDTH) { modifier, pressed ->
                Image(painterResource(R.drawable.done_icon), null, modifier,
                    colorFilter = if (pressed) InvertedPillIconColors else null)
            }
        } else {
            BrowserActionPill(grid, actionPillTop, "Cancel search", ::showAll) { modifier, pressed ->
                Canvas(modifier) {
                    drawCircle(if (pressed) Color.Black else Color.White)
                    val cross = if (pressed) Color.White else Color.Black
                    val arm = size.minDimension / 6f
                    val stroke = size.minDimension / 10f
                    drawLine(cross, center - Offset(arm, arm), center + Offset(arm, arm), stroke)
                    drawLine(cross, center - Offset(arm, -arm), center + Offset(arm, -arm), stroke)
                }
            }
        }
    }

    val density = LocalDensity.current
    val rowHeight = with(density) { (126f * grid.scale).dp.roundToPx() }
    val compactHeight = with(density) { (98f * grid.scale).dp.roundToPx() }
    val gap = with(density) { ((if (folderRows) folderRowGap else 14f) * grid.scale).dp.roundToPx() }
    val viewport = with(density) { (listHeight * grid.scale).dp.roundToPx() }
    val headerHeight = if (listHeader == null) 0 else with(density) { (listHeaderHeight * grid.scale).dp.roundToPx() }
    val geometry = remember(rows, folderRows, rowHeight, compactHeight, gap, headerHeight) {
        BrowserListGeometry(IntArray(rows.size) { index ->
            if (folderRows && rows[index].subtitle.isEmpty()) compactHeight else rowHeight
        }, gap, headerHeight)
    }
    val rowContent: @Composable (BrowserRow, Boolean, Boolean, (Int) -> Boolean) -> Unit =
        { row, lifted, rowInteractive, moveBy ->
            val title = row.title
            val selected = row.id == selectedId
            val showIndicator = selected && showPlayback && (!folderRows || row.audio)
            Box(Modifier.fillMaxWidth().height(((if (folderRows && row.subtitle.isEmpty()) 98f else 126f) * grid.scale).dp)
                .clip(RoundedCornerShape(((if (folderRows) 28f else 36f) * grid.scale).dp))
                .background(if (selected) Color.White else if (lifted) Color(0xff333333) else Color.Transparent)
                .semantics(mergeDescendants = true) {
                    this.selected = selected
                    if (showIndicator) stateDescription = if (playing) "Playing" else "Paused"
                }
                .then(if (reordering) Modifier else Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onLongClickLabel = if (trackRows || row.audio) "Track options" else null,
                    onLongClick = onLongClick?.let { { it(row.id) } }
                        ?: if (trackRows || row.audio) { { trackOptions.open(row.id) } } else null,
                    onClick = { onSelect(row.id) }))) {
                val textColor = if (selected) Color.Black else Color.White
                row.rowIcon?.let { asset ->
                    Image(painterResource(asset), null,
                        Modifier.align(Alignment.CenterStart).padding(start = ((if (asset == R.drawable.folder_previous_folder) 27f else 36f) * grid.scale).dp)
                            .size(((if (asset == R.drawable.folder_previous_folder) 60f else 48f) * grid.scale).dp), contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(if (selected) Color.Black else if (row.audio) Color(0xffaaaaaa) else Color.White))
                }
                val textInset = when {
                    reordering -> 130f
                    folderRows -> folderTextInset
                    else -> 32f
                }
                Column(Modifier.fillMaxSize().padding(start = (textInset * grid.scale).dp,
                    end = ((if (showIndicator) 100f else 28f) * grid.scale).dp)) {
                    PlayerLabel(title, Modifier.fillMaxWidth().height(((if (folderRows && row.subtitle.isEmpty()) 98f else 76f) * grid.scale).dp),
                        (if (folderRows) 54f else 58f) * grid.scale, alignment = Alignment.CenterStart, color = textColor, marquee = true)
                    if (row.subtitle.isNotEmpty()) PlayerLabel(row.subtitle,
                        Modifier.fillMaxWidth().height((42f * grid.scale).dp),
                        34f * grid.scale, alignment = Alignment.CenterStart, color = textColor, marquee = true)
                }
                if (reordering) TrackReorderHandle(grid, row.title, textColor, rowInteractive, moveBy)
                if (showIndicator) Image(painterResource(if (playing) R.drawable.track_play_indicator else R.drawable.player_pause),
                    null, Modifier.align(Alignment.CenterEnd).padding(end = ((if (folderRows) 56f else 42f) * grid.scale).dp)
                        .size(((if (folderRows) 44f else 48f) * grid.scale).dp), contentScale = ContentScale.Fit,
                    colorFilter = if (playing) null else ColorFilter.tint(Color.Black))
            }
        }
    val listModifier = grid.place(if (showSearch) 53f else 42f, listTop + listOffset, 827f, listHeight)
    val railTop = (scrollbarTop ?: (listTop + if (showSearch) 19f else 16f)) + listOffset
    val railHeight = 708f - listOffset
    if (reordering) {
        val ids = remember(rows) { rows.map { it.id } }
        ReorderableTrackList(
            listModifier, grid, rows, ids, scroll, enabled = true,
            trailingGap = false,
            onMove = { original, id, target -> onMove(id, original[target]) },
            scrollbar = { shown, enabled ->
                if (showScrollbar) {
                    val previewTitles = object : AbstractList<String>() {
                        override val size get() = shown.size
                        override fun get(index: Int) = shown[index].title
                    }
                    BrowserScrollbar(grid, scroll, geometry, viewport, previewTitles, searchName,
                        proportionalScrollbar || !showSearch, railTop, enabled, railHeight)
                }
            },
            rowContent = rowContent
        )
    } else {
        LazyColumn(listModifier, state = scroll) {
            if (listHeader != null) item(key = "browser:list-header") {
                Box(Modifier.fillMaxWidth().height((listHeaderHeight * grid.scale).dp)) { listHeader() }
            }
            items(rows.size, key = { rows[it].id }) { index ->
                Column {
                    rowContent(rows[index], false, true) { false }
                    if (index != rows.lastIndex) Spacer(Modifier.height(((if (folderRows) folderRowGap else 14f) * grid.scale).dp))
                }
            }
        }
    }
    if (titles.isEmpty() && emptyMessage.isNotEmpty()) PlayerLabel(emptyMessage, grid.place(83f, 312f + listOffset, 760f, 88f), 46f * grid.scale,
        alignment = Alignment.CenterStart)
    if (showScrollbar && !reordering) BrowserScrollbar(grid, scroll, geometry, viewport, titles, searchName,
        proportional = proportionalScrollbar || heading == "ALBUM TRACKS" || !showSearch,
        top = railTop, height = railHeight)

    if (searching) AlertDialog(onDismissRequest = { searching = false }, title = { Text("Search $searchName") },
        text = { OutlinedTextField(draft, onValueChange = { onSearchEdited(); draft = it }, singleLine = true, label = { Text("Search $searchName") }) },
        confirmButton = { TextButton(onClick = { onQuery(draft.trim()); searching = false }) { Text("Search") } },
        dismissButton = { TextButton(onClick = ::showAll) { Text("Show all") } })
}

@Composable
private fun BrowserScrollbar(grid: PlayerGrid, scroll: LazyListState, geometry: BrowserListGeometry,
    viewport: Int, titles: List<String>, searchName: String, proportional: Boolean, top: Float,
    enabled: Boolean = true, height: Float = 708f) {
    val maximum = geometry.maximum(viewport)
    val pixels = geometry.pixels(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset).coerceIn(0, maximum)
    Scrollbar(grid, pixels, maximum, scroll.isScrollInProgress, { value ->
        val target = geometry.position(value.coerceIn(0, maximum))
        scroll.scrollToItem(target.index, target.offset)
    }, titles, searchName, proportional, top, true, enabled, height, viewport.toFloat())
}

private val ColorScrollRail = Color(0xff494949)

@Composable
internal fun TrackScrollbar(grid: PlayerGrid, scroll: ScrollState, titles: List<String>, searchName: String, proportional: Boolean = false, top: Float = 312f, showAlphabetIndicator: Boolean = true) {
    Scrollbar(grid, scroll.value, scroll.maxValue, scroll.isScrollInProgress, { scroll.scrollTo(it) },
        titles, searchName, proportional, top, showAlphabetIndicator)
}

@Composable
internal fun QueueScrollbar(grid: PlayerGrid, scroll: LazyListState, rowPx: Float, viewportPx: Float,
    titles: List<String>, showAlphabetIndicator: Boolean = true, label: String = "queue", top: Float = 294f, enabled: Boolean = true) {
    val maximum = (titles.size * rowPx - viewportPx).roundToInt().coerceAtLeast(0)
    val pixels = (scroll.firstVisibleItemIndex * rowPx + scroll.firstVisibleItemScrollOffset).roundToInt().coerceAtMost(maximum)
    Scrollbar(grid, pixels, maximum, scroll.isScrollInProgress, { value ->
        scroll.scrollToItem((value / rowPx).toInt(), (value % rowPx).roundToInt())
    }, titles, label, true, top, showAlphabetIndicator, enabled)
}

@Composable
private fun Scrollbar(grid: PlayerGrid, value: Int, maximum: Int, scrolling: Boolean,
    scrollTo: suspend (Int) -> Unit, titles: List<String>, searchName: String,
    proportional: Boolean, top: Float, showAlphabetIndicator: Boolean, enabled: Boolean = true,
    height: Float = 708f, viewportPx: Float? = null) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val railHeight = height * grid.scale
    // Album tracks use a proportional thumb; other browsers retain the supplied pill ratio.
    val viewport = viewportPx ?: with(density) { (700f * grid.scale).dp.toPx() }
    val pillHeight = if (proportional) (railHeight * viewport / (maximum + viewport)).coerceIn(88f * grid.scale, railHeight)
        else 88f * grid.scale
    val pillWidth = 88f * grid.scale * 2.9479708f / 9.6478851f
    val travelPx = with(density) { (railHeight - pillHeight).dp.toPx() }
    val fraction = if (maximum > 0) value.toFloat() / maximum else 0f
    var dragging by remember { mutableStateOf(false) }
    val currentFraction by rememberUpdatedState(fraction)
    val currentMax by rememberUpdatedState(maximum)
    val scrollable = maximum > 0
    val canScroll = scrollable && enabled
    val jump: (Float) -> Unit = { value ->
        scope.launch { scrollTo((value.coerceIn(0f, 1f) * maximum).roundToInt()) }
    }
    val latestJump by rememberUpdatedState(jump)

    Box(grid.place(908f, top, 48f, height)
        .semantics {
            contentDescription = "$searchName scrollbar"
            if (showAlphabetIndicator) stateDescription = fastScrollLetter(titles, fraction)
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            setProgress { if (canScroll) { jump(it); true } else false }
        }
        .pointerInput(travelPx, canScroll) {
            if (!canScroll) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val pillTop = currentFraction * travelPx
                val pillHeightPx = with(density) { pillHeight.dp.toPx() }
                // Grabbing the pill preserves the finger's offset; tapping the rail centers it.
                val grabOffset = if (down.position.y in pillTop..(pillTop + pillHeightPx))
                    down.position.y - pillTop else pillHeightPx / 2f
                dragging = true
                down.consume()
                latestJump(fastScrollFraction(down.position.y - grabOffset, travelPx))
                try {
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        if (currentMax > 0) latestJump(fastScrollFraction(change.position.y - grabOffset, travelPx))
                    } while (true)
                } finally {
                    dragging = false
                }
            }
        }) {
        Box(Modifier.align(Alignment.Center).width((24f * grid.scale).dp).fillMaxHeight().background(ColorScrollRail))
        if (scrollable) Image(painterResource(R.drawable.track_scroll_pill), null,
            Modifier.align(Alignment.TopCenter).offset(y = ((railHeight - pillHeight) * fraction).dp)
                .size(pillWidth.dp, pillHeight.dp), contentScale = if (proportional) ContentScale.FillBounds else ContentScale.Fit)
    }
    if (showAlphabetIndicator && scrollable && (dragging || scrolling)) {
        PlayerLabel(fastScrollLetter(titles, fraction),
            grid.place(806f, top + (height - 88f) * fraction, 88f, 88f)
                .clip(RoundedCornerShape(percent = 50)).background(ColorScrollRail),
            54f * grid.scale, bold = true)
    }
}
