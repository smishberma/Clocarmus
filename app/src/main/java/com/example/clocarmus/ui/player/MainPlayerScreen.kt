package com.example.clocarmus.ui.player

import com.example.clocarmus.library.trackFilePath
import com.example.clocarmus.playback.shuffle.ShuffleCollection

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import com.example.clocarmus.ui.LocalInactivityDimming
import com.example.clocarmus.ui.ClocarmusAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clocarmus.R
import com.example.clocarmus.library.FolderFilter
import com.example.clocarmus.library.folderFilterPaths
import com.example.clocarmus.library.releaseYear
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.example.clocarmus.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val VOLUME_SLIDER_TOP = 61f
private const val VOLUME_SLIDER_HEIGHT = 83f
internal const val VOLUME_SLIDER_CENTER_Y = VOLUME_SLIDER_TOP + VOLUME_SLIDER_HEIGHT / 2
private const val PLAYER_LEFT_COLUMN_X = 139f
private const val PLAYER_RIGHT_COLUMN_X = 1000f - PLAYER_LEFT_COLUMN_X
private const val PLAYER_REPEAT_SHUFFLE_Y = 554f
private const val ACTIVE_PLAYBACK_TOGGLE_SIZE = 92f

/** A uniformly scaled reference grid, centered within each half of the landscape display. */
internal class PlayerGrid(width: Float, height: Float) {
    val scale = minOf(width / 1000f, height / 1236f)
    private val left = (width - 1000f * scale) / 2
    private val top = (height - 1236f * scale) / 2

    fun place(x: Float, y: Float, width: Float, height: Float) = Modifier
        .offset((left + x * scale).dp, (top + y * scale).dp)
        .size((width * scale).dp, (height * scale).dp)

    fun touchTarget(cx: Float, cy: Float, visualSize: Float): Modifier {
        val side = maxOf(48f, visualSize * scale)
        return Modifier.offset((left + cx * scale - side / 2).dp, (top + cy * scale - side / 2).dp)
            .size(side.dp)
    }
}

/** Normal transport observes the process playback session; reference previews use local fixtures. */
@Composable
internal fun MainPlayerScreen(referencePreview: Boolean = false, menuPreview: Boolean = false, tracksPreview: Boolean = false, artistsPreview: String? = null, albumsPreview: String? = null, playlistsPreview: String? = null, genresPreview: String? = null, collectionsPreview: String? = null, foldersPreview: String? = null, queuePreview: Boolean = false, settingsPreview: String? = null, initialPlaylists: PlaylistLibrary? = null, onPlaylistsChanged: (PlaylistLibrary) -> Unit = {}, freshStartup: Boolean = false, podcasts: Boolean = false) {
    val context = LocalContext.current
    val fixture = referencePreview || menuPreview || tracksPreview || artistsPreview != null || albumsPreview != null || playlistsPreview != null || genresPreview != null || collectionsPreview != null || foldersPreview != null || settingsPreview != null || queuePreview
    val owner = context.applicationContext as com.example.clocarmus.ClocarmusApplication
    val repository = remember(podcasts) { if (podcasts) owner.podcastLibrary else owner.library }
    val podcastSource = owner.podcastDirectory?.uri
    val podcastPicker = rememberPodcastDirectoryPicker { owner.switchPodcastMode(true, showBrowser = true) }
    val librarySnapshot by repository.state.collectAsState()
    val portableActions = if (fixture || podcasts) null else rememberPortablePlaylistActions(repository)
    val portablePlaylists = if (fixture) emptyList() else librarySnapshot.portablePlaylists
    val filterPreview = if (referencePreview) (context as? com.example.clocarmus.MainActivity)
        ?.intent?.getStringExtra("filter_preview") else null
    val previewFolders = remember {
        folderFilterPaths(listOf(
            FolderEntry("music", "Music 01"),
            FolderEntry("a", "Subfolder A", "music"),
            FolderEntry("a1", "Archive", "a"),
            FolderEntry("b", "Subfolder B", "music"),
            FolderEntry("oriental", "Music oriental", "music"),
            FolderEntry("oriental1", "Albums", "oriental")
        ))
    }
    var previewFilter by remember {
        mutableStateOf(FolderFilter("music", enabled = filterPreview in setOf("enabled", "active"))
            .checkBranch(listOf("b"), false).checkBranch(listOf("oriental"), false))
    }
    val appliedFilter = if (fixture) previewFilter else librarySnapshot.folderFilter
    var filterDraftJson by rememberSaveable { mutableStateOf<String?>(null) }
    val filterDraft by remember(appliedFilter) {
        derivedStateOf {
            FolderFilter.decode(filterDraftJson)?.takeIf { it.source == appliedFilter.source } ?: appliedFilter
        }
    }
    var filterSaving by remember { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(filterPreview in setOf("enabled", "disabled")) }
    val openFilter: () -> Unit = {
        if (!filterOpen) {
            filterDraftJson = null
            filterOpen = true
        }
    }
    val activity = context as? com.example.clocarmus.MainActivity
    val launcher = activity?.launcher
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var drawerOpening by remember { mutableIntStateOf(0) }
    var drawerMenuOpen by remember(drawerOpen, drawerOpening) { mutableStateOf(false) }
    val drawerApps = if (launcher?.enabled == true) rememberDrawerApps() else null
    LaunchedEffect(launcher?.enabled) { if (launcher?.enabled != true) drawerOpen = false }
    val albumArtPreview = referencePreview && activity?.intent?.getBooleanExtra("album_art_preview", false) == true
    val analogClockPreview = referencePreview && activity?.intent?.getBooleanExtra("analog_clock_preview", false) == true
    val settingsPreferences = remember { context.getSharedPreferences("player-settings", Context.MODE_PRIVATE) }
    var settings by remember {
        val initial = if (referencePreview) PlayerSettings(sources = if (settingsPreview == "settings-folders") setOf("music") else setOf("music", "oriental", "mix")) else loadPlayerSettings(settingsPreferences)
        mutableStateOf((when {
            albumArtPreview -> initial.selectBackgroundType(BackgroundType.ALBUM_ART)
            settingsPreview == "settings-background-gradient" -> initial.selectBackground(PlayerBackground.GRADIENT_DEFAULT)
            else -> initial
        }).copy(
            clock = when (settingsPreview) {
                "settings-clock-vertical" -> ClockStyle.VERTICAL
                "settings-clock-lcd" -> ClockStyle.SEGMENTED
                "settings-clock-dotmatrix" -> ClockStyle.DOT_MATRIX
                else -> initial.clock
            },
            clockType = if (analogClockPreview || settingsPreview == "settings-clock-classic") ClockType.ANALOG else initial.clockType,
            analogClock = if (analogClockPreview) {
                when (activity?.intent?.getStringExtra("analog_clock_style")) {
                    "clear-minimal" -> AnalogClockStyle.CLEAR_MINIMAL
                    "detailed" -> AnalogClockStyle.DETAILED
                    else -> initial.analogClock
                }
            } else initial.analogClock,
            divider = when (settingsPreview) {
                "settings-divider-dotted" -> DividerStyle.DOTTED
                "settings-divider-squiggly" -> DividerStyle.SQUIGGLY
                "settings-divider-beam" -> DividerStyle.BEAM
                "settings-divider-animated" -> DividerStyle.EQUALIZER
                else -> initial.divider
            }
        ).let { selected ->
            if (selected.divider in staticDividerStyles) selected.selectStaticDivider(selected.divider) else selected
        })
    }
    val settingsScope = rememberCoroutineScope()
    var settingsBusy by remember { mutableStateOf(false) }
    var settingsError by remember { mutableStateOf<String?>(null) }
    val updateSettings: (PlayerSettings) -> Unit = { next ->
        if (!settingsBusy) {
            val previous = settings
            settings = next
            if (!referencePreview) {
                settingsBusy = true
                settingsScope.launch {
                    try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { savePlayerSettings(settingsPreferences, next) } }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (exception: Exception) {
                        settings = previous
                        // A failed commit can still update SharedPreferences' memory cache.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { savePlayerSettings(settingsPreferences, previous) }
                        }
                        settingsError = exception.message ?: "Could not save settings. Please try again."
                    }
                    finally { settingsBusy = false }
                }
            }
        }
    }
    settingsError?.let { message -> AlertDialog(
        onDismissRequest = { settingsError = null }, title = { androidx.compose.material3.Text("Could not save settings") },
        text = { androidx.compose.material3.Text(message) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { settingsError = null }) { androidx.compose.material3.Text("OK") } }) }
    val dimming = LocalInactivityDimming.current
    SideEffect {
        activity?.setStatusBarVisible(settings.statusBar)
        dimming?.setEnabled(!referencePreview && settings.inactivityScreenDimming)
    }
    val settingsFolderTree = if (fixture) remember(settings.sources, settings.exclusions) { settings.folderTree(demoFolderTree) } else librarySnapshot.folders
    val playlistPreferences = remember { context.getSharedPreferences("demo-playlists", Context.MODE_PRIVATE) }
    var previewPlaylistLibrary by remember { mutableStateOf(if (collectionsPreview != null) collectionsFixture(collectionsPreview) else if (playlistsPreview != null) playlistFixture(playlistsPreview) else initialPlaylists ?: loadPlaylists(playlistPreferences)) }
    var pendingPlaylistLibrary by remember { mutableStateOf<PlaylistLibrary?>(null) }
    val playlistWriteMutex = remember { kotlinx.coroutines.sync.Mutex() }
    val playlistLibrary = if (fixture) previewPlaylistLibrary else pendingPlaylistLibrary ?: librarySnapshot.playlists
    val membershipInputs = MembershipInputs(playlistLibrary, portablePlaylists)
    val membership = rememberPlaylistMembership(membershipInputs)
    val editPlaylists: ((PlaylistLibrary) -> PlaylistLibrary) -> Unit = { edit ->
        if (fixture) previewPlaylistLibrary = edit(previewPlaylistLibrary)
        else {
            val next = edit(pendingPlaylistLibrary ?: librarySnapshot.playlists)
            pendingPlaylistLibrary = next
            // Acquire in UI command order; finish accepted writes across activity recreation.
            settingsScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    playlistWriteMutex.withLock {
                        try { repository.editPlaylists(edit) }
                        catch (exception: Exception) { settingsError = exception.message ?: "Could not save playlists" }
                        finally { if (pendingPlaylistLibrary === next) pendingPlaylistLibrary = null }
                    }
                }
            }
        }
    }
    val updatePlaylists: (PlaylistLibrary) -> Unit = { next ->
        editPlaylists { current -> if (fixture) next else next.copy(imported = current.imported) }
    }
    val resetPending = remember { !referencePreview && com.example.clocarmus.ui.startup.loadOnboarding(context.getSharedPreferences("onboarding", 0)).resetPending }
    val playlistTracks = if (!fixture) librarySnapshot.tracks else remember { (demoTracks + demoLibraryTracks + genreReferenceTracks + playlistFixtureTracks + demoPlayerTrack + demoFolderTree.entries.mapNotNull { it.track }).distinctBy { it.id } }
    val tracksById = if (fixture) remember(playlistTracks) { playlistTracks.associateBy { it.id } }
        else librarySnapshot.tracksById
    LaunchedEffect(Unit) {
        if (fixture && playlistsPreview == null && collectionsPreview == null && !resetPending && !settingsPreferences.getBoolean("demoLibraryRemoved", false)) {
            var next = playlistLibrary
            playlistTracks.filterNot { it.id.startsWith("playlist:") }.forEachIndexed { i, track -> next = next.imported(track.id, i.toLong()) }
            updatePlaylists(next)
        }
    }
    val recordDemoStart: (TrackMenuEntry) -> Unit = { if (fixture) updatePlaylists(playlistLibrary.playbackStarted(it, System.currentTimeMillis())) }
    val volume = rememberMediaVolumeSlider(referencePreview)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, fixture, repository) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !fixture) {
                repository.refresh(trigger = com.example.clocarmus.library.ScanTrigger.FOREGROUND)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val playback = remember(podcasts) { if (fixture) null else if (podcasts) owner.podcastPlayback else owner.playback }
    var playing by if (fixture) remember { mutableStateOf(referencePreview) } else playback!!.playingState
    var position by if (fixture) remember { mutableStateOf(113f) } else playback!!.positionState
    var shuffle by if (fixture) remember { mutableStateOf(true) } else playback!!.shuffleState
    var repeat by if (fixture) remember { mutableStateOf(0) } else playback!!.repeatState
    var menuOpen by rememberSaveable { mutableStateOf(settingsPreview != null || queuePreview || menuPreview || tracksPreview || artistsPreview != null || albumsPreview != null || playlistsPreview != null || genresPreview != null || foldersPreview != null) }
    var menuPage by rememberSaveable { mutableIntStateOf(if (menuPreview)
        activity?.intent?.getIntExtra("menu_page_preview", 0)?.coerceIn(0, 1) ?: 0 else 0) }
    var queueOpen by rememberSaveable { mutableStateOf(queuePreview) }
    val queueScroll = rememberLazyListState()
    var tracksOpen by rememberSaveable { mutableStateOf(tracksPreview) }
    var browserStack by rememberSaveable { mutableStateOf(arrayListOf<BrowserDestination>().apply {
        if (settingsPreview != null) add(BrowserDestination("settings"))
        if (foldersPreview != null) add(BrowserDestination("folders", directory = if (foldersPreview == "folder-directory") "music" else null))
        if (artistsPreview != null) {
            add(BrowserDestination("artists", artist = "Ripple"))
            if (artistsPreview != "artists") add(BrowserDestination("detail", artist = "Ripple"))
            if (artistsPreview == "artist-tracks" || artistsPreview == "artist-albums")
                add(BrowserDestination(if (artistsPreview == "artist-tracks") "tracks" else "albums", artist = "Ripple"))
        }
        if (playlistsPreview != null) {
            add(BrowserDestination("playlist-list"))
            val id = when (playlistsPreview) {
                "playlist-favorites", "playlist-favorites-empty" -> FAVORITES
                "playlist-added", "playlist-added-empty" -> RECENT_ADDED
                "playlist-played", "playlist-played-empty" -> RECENT_PLAYED
                "playlist-custom" -> "demo:trip"
                "playlist-custom-empty" -> "demo:empty"
                else -> null
            }
            if (id != null) add(BrowserDestination("playlist-detail", playlistId = id))
        }
        if (genresPreview != null) {
            add(BrowserDestination("genre-list"))
            if (genresPreview != "genres") add(BrowserDestination("genre-options", genre = "alternative rock"))
            if (genresPreview in setOf("genre-tracks", "genre-artists", "genre-albums"))
                add(BrowserDestination(genresPreview, genre = "alternative rock"))
        }
        if (albumsPreview != null) {
            add(BrowserDestination("album-list"))
            if (albumsPreview != "albums") add(BrowserDestination("album-options", album = AlbumIdentity("Saffron", "Artist")))
            if (albumsPreview == "album-tracks") add(BrowserDestination("album-tracks", album = AlbumIdentity("Saffron", "Artist")))
        }
    }) }
    val podcastRecords = remember(librarySnapshot.records, podcastSource, podcasts) {
        if (!podcasts) emptyList() else librarySnapshot.records.filter { record ->
            record.paths.any { it.source == podcastSource } &&
                record.availability == com.example.clocarmus.library.Availability.AVAILABLE
        }
    }
    val podcastUnavailable = podcasts && podcastSource != null && !librarySnapshot.summary.running &&
        librarySnapshot.folders.source(podcastSource)?.available == false
    val navigate: (BrowserDestination) -> Unit = { browserStack = ArrayList(browserStack + it) }
    val browsingOpen = menuOpen || browserStack.isNotEmpty()
    val artistStates = rememberSaveableStateHolder()
    val initialSelectedId = if (foldersPreview == "folder-directory") "folder:alley" else if (genresPreview == "genre-tracks") "genre:track:2" else if (artistsPreview == "artist-tracks") "artist:Ripple:18" else if (albumsPreview == "album-tracks") "album:Saffron:3" else if (playlistsPreview == "playlist-favorites") "playlist:Love" else if (playlistsPreview in setOf("playlist-added", "playlist-custom")) "playlist:Ripple" else demoPlayerTrack.id
    var queue by if (!fixture) playback!!.queueState else remember { mutableStateOf(if (resetPending) TrackQueue() else if (queuePreview) TrackQueue.fromTracks(demoTracks.map { it.id }, "Pebble") else TrackQueue.fromTracks(
        listOf(initialSelectedId) + demoTracks.map { it.id }.filterNot { it == initialSelectedId }, initialSelectedId, shuffle)) }
    LaunchedEffect(queueOpen) {
        if (queueOpen) {
            withFrameNanos { }
            queueScroll.scrollToItem(queue.currentIndex.coerceAtLeast(0))
        }
    }
    val selectedTrackId = queue.current?.trackId
    var timestampEpisode by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(timestampEpisode, selectedTrackId) {
        if (timestampEpisode != null && timestampEpisode != selectedTrackId &&
            browserStack.lastOrNull()?.page == "podcast-timestamps") {
            browserStack = ArrayList(browserStack.dropLast(1))
            timestampEpisode = null
        }
    }
    val selectedTrack = tracksById[selectedTrackId]?.let { track ->
        // Explicit debug fixture, separate from the embedded-only runtime artwork path.
        if (albumArtPreview && track.id == demoPlayerTrack.id) {
            track.copy(artworkPath = java.io.File(context.filesDir, "reference-album-art.jpg").absolutePath)
        } else track
    }
    val albumArtBackground = rememberAlbumArtBackground(
        !podcasts && settings.backgroundType == BackgroundType.ALBUM_ART, selectedTrackId, selectedTrack?.artworkPath,
        if (fixture) ArtworkSelectionTiming() else playback!!.artworkSelection)
    val selectedTitle = selectedTrack?.title
    val durationSeconds = selectedTrack?.durationSeconds?.takeIf { it > 0 }
    val duration = durationSeconds?.toFloat()
    var seekPreview by remember(queue.currentId, duration) { mutableStateOf<Float?>(null) }
    val displayedPosition = seekPreview?.let { it * (duration ?: 0f) } ?: position
    val seekable = selectedTrack?.available == true && duration != null
    var trackQuery by rememberSaveable { mutableStateOf("") }
    val trackScroll = rememberLazyListState()
    val previewExcluded = if (fixture) librarySnapshot.filteredOutIds else emptySet()
    // Keep the source identity across library emissions that leave the track list unchanged.
    val trackSource = remember(playlistTracks, fixture, previewExcluded) {
        if (fixture) demoTracks.filterNot { it.id in previewExcluded } else playlistTracks
    }
    val allTrackResults by produceState<TrackBrowserResults?>(null, trackSource, fixture) {
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            val sorted = if (fixture) trackSource else
                trackSource.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            TrackBrowserResults(sorted, "", trackSource)
        }
    }
    val sortedResults = allTrackResults
    val requestedTrackQuery = trackQuery
    val trackResults = if (requestedTrackQuery.isBlank()) sortedResults else {
        val filteredResults by produceState<TrackBrowserResults?>(null, sortedResults, requestedTrackQuery) {
            value = withContext(kotlinx.coroutines.Dispatchers.Default) {
                sortedResults?.search(requestedTrackQuery)
            }
        }
        filteredResults
    }
    // Both the published library track list and the preview source already exclude filtered tracks.
    val visibleTracks = trackResults?.takeIf { it.isFrom(trackSource) }?.tracks.orEmpty()
    var previousTrackQuery by rememberSaveable { mutableStateOf(trackQuery) }
    LaunchedEffect(trackResults?.query) {
        val completedQuery = trackResults?.query ?: return@LaunchedEffect
        if (previousTrackQuery != completedQuery) trackScroll.scrollToItem(0)
        previousTrackQuery = completedQuery
    }
    val available: (String) -> Boolean = { id -> tracksById[id]?.available == true }
    LaunchedEffect(Unit) {
        // A fresh process follows autoplay (off by default); recreation retains transport state.
        if (fixture && freshStartup && !referencePreview) playing = settings.autoplay && selectedTrack?.available == true
    }
    val stepTrack: (Int) -> Unit = { direction ->
        if (!fixture) playback!!.step(direction) else queue = queue.step(direction, available)
        if (playing) queue.current?.trackId?.let { id -> tracksById[id]?.let(recordDemoStart) }
        if (fixture) position = 0f
    }
    LaunchedEffect(playback?.notice) {
        playback?.notice?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            playback.dismissNotice()
        }
    }
    if (!fixture) playback!!.warning?.let { message ->
        AlertDialog(onDismissRequest = playback::dismissWarning,
            text = { androidx.compose.material3.Text(message) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = playback::dismissWarning) { androidx.compose.material3.Text("OK") } })
    }
    LaunchedEffect(playing, queue.currentId, duration, repeat, referencePreview) {
        if (fixture && playing && !referencePreview && duration != null) {
            while (true) {
                delay(1000)
                position = (position + 1f).coerceAtMost(duration)
                if (position >= duration) {
                    val completion = queue.complete(repeat, available)
                    queue = completion.queue
                    playing = completion.playing
                    if (playing) {
                        position = 0f
                        tracksById[queue.current?.trackId]?.let(recordDemoStart)
                    }
                    else break
                }
            }
        }
    }
    var optionsOccurrence by rememberSaveable { mutableStateOf<String?>(null) }
    var optionsTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var infoRequest by rememberSaveable { mutableStateOf<TrackInfoRequest?>(null) }
    var infoScroll by rememberSaveable(stateSaver = ScrollState.Saver) { mutableStateOf(ScrollState(0)) }
    val openInfo: (TrackInfoRequest) -> Unit = { request ->
        infoScroll = ScrollState(0)
        infoRequest = request
    }
    var optionsCollections by rememberSaveable { mutableStateOf(false) }
    var optionsCompleted by rememberSaveable { mutableIntStateOf(0) }
    var collectionsTarget by remember { mutableStateOf(if (collectionsPreview != null && collectionsPreview != "collections-member") selectedTrackId else null) }
    var collectionNaming by remember { mutableStateOf(false) }
    var collectionDraft by remember { mutableStateOf("") }
    val collectionsOpen = optionsCollections || (collectionsTarget != null && collectionsTarget == selectedTrackId && !menuOpen)
    val membershipTarget = if (optionsCollections) optionsTarget else collectionsTarget
    val closeCollections: () -> Unit = {
        if (optionsCollections) optionsCollections = false else collectionsTarget = null
        collectionNaming = false; collectionDraft = ""
    }
    LaunchedEffect(selectedTrackId, menuOpen) {
        if (!optionsCollections && (collectionsTarget != selectedTrackId || menuOpen)) {
            collectionsTarget = null; collectionNaming = false; collectionDraft = ""
        }
    }
    BackHandler(enabled = !filterOpen && collectionsOpen && optionsTarget == null) {
        if (collectionNaming) { collectionNaming = false; collectionDraft = "" } else closeCollections()
    }
    var dialog by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchOwner by remember { mutableStateOf<PlayerPaneDestination?>(null) }
    var playlistEditing by remember { mutableStateOf(false) }
    var editingOwner by remember { mutableStateOf<PlayerPaneDestination?>(null) }
    val browsingReturn = rememberBrowsingReturnInactivity(browsingOpen, suspended = filterOpen || dialog != null || searchOpen || playlistEditing || optionsTarget != null || infoRequest != null) {
        queueOpen = false
        tracksOpen = false
        browserStack = arrayListOf()
        menuOpen = false
    }
    LaunchedEffect(queueOpen, optionsTarget, infoRequest) {
        if (queueOpen && optionsTarget == null && infoRequest == null) browsingReturn.trackSelected()
    }
    LaunchedEffect(trackScroll, browsingReturn) {
        snapshotFlow { tracksOpen && browserStack.isEmpty() && trackScroll.isScrollInProgress }.collect { browsingReturn.setScrolling(it) }
    }
    LaunchedEffect(trackScroll, browsingReturn) {
        snapshotFlow { trackScroll.firstVisibleItemIndex to trackScroll.firstVisibleItemScrollOffset }.collect { browsingReturn.interaction() }
    }
    val settingsShortcut = remember { SettingsShortcut(settingsPreview == "settings-shortcut") }
    val returnToPlayer: () -> Unit = {
        settingsShortcut.open = false
        browsingReturn.cancel()
        drawerOpen = false
        collectionNaming = false
        collectionDraft = ""
        optionsCollections = false
        infoRequest = null
        optionsTarget = null
        optionsOccurrence = null
        queueOpen = false
        collectionsTarget = null
        dialog = null
        searchOpen = false
        playlistEditing = false
        browserStack = arrayListOf()
        tracksOpen = false
        menuOpen = false
    }
    val leaveFilter: (Boolean) -> Unit = leave@{ toPlayer ->
        if (filterSaving) return@leave
        val next = filterDraft
        val close = {
            filterOpen = false
            filterDraftJson = null
            if (toPlayer) returnToPlayer()
        }
        when {
            next == appliedFilter -> close()
            fixture -> { previewFilter = next; close() }
            else -> {
                filterSaving = true
                settingsScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    withContext(NonCancellable) {
                        try {
                            repository.applyFolderFilter(next)
                            val excluded = repository.state.value.filteredOutIds
                            if (infoRequest?.trackId in excluded) infoRequest = null
                            if (optionsTarget in excluded) {
                                optionsTarget = null
                                optionsOccurrence = null
                                optionsCollections = false
                            }
                            close()
                        } catch (exception: Exception) {
                            settingsError = exception.message ?: "Could not save the folder filter"
                        } finally {
                            filterSaving = false
                        }
                    }
                }
            }
        }
    }
    val goBack: () -> Unit = {
        browsingReturn.interaction()
        when {
            podcasts && settingsShortcut.open -> settingsShortcut.open = false
            filterOpen -> leaveFilter(false)
            queueOpen -> { queueOpen = false; menuOpen = false; browsingReturn.cancel() }
            browserStack.isNotEmpty() -> browserStack = ArrayList(browserStack.dropLast(1))
            tracksOpen -> tracksOpen = false
            else -> { browsingReturn.cancel(); menuOpen = false }
        }
    }
    BackHandler(enabled = filterOpen || (browsingOpen && optionsTarget == null && infoRequest == null), onBack = goBack)
    val selectTrack: (String, List<TrackMenuEntry>, ShuffleCollection) -> Unit = { id, tracks, source ->
        if (!fixture) {
            val selectedStack = browserStack
            val selectingFromTracks = tracksOpen
            playback!!.selectBrowserCollection(tracks, id, source) {
                if (browserStack === selectedStack && tracksOpen == selectingFromTracks) {
                    if (podcasts) returnToPlayer() else browsingReturn.trackSelected()
                }
            }
        } else {
            val playable = playableTrack(tracks, id)
            if (playable != null) {
                queue = TrackQueue.fromTracks(tracks.map { it.id }, playable.id, shuffle)
                position = 0f
                playing = true
                recordDemoStart(playable)
                browsingReturn.trackSelected()
            } else Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    val selectPlaylistOccurrence: (List<TrackMenuEntry>, Int, ShuffleCollection) -> Unit = { tracks, index, source ->
        val selectedStack = browserStack
        playback?.selectPlaylistOccurrence(tracks.trackIdView(), index, source) {
            if (browserStack === selectedStack) {
                if (podcasts) returnToPlayer() else browsingReturn.trackSelected()
            }
        }
    }
    val shuffleTracks: (List<TrackMenuEntry>, ShuffleCollection, TrackBrowserResults?) -> Unit = shuffle@{ tracks, source, results ->
        if (fixture) {
            val first = tracks.filter { it.available }.random()
            shuffle = true
            queue = TrackQueue.fromTracks(tracks.map { it.id }, first.id, shuffle = true)
            position = 0f
            playing = true
            recordDemoStart(first)
        } else if (results != null) playback!!.shuffleAll(results, source)
        else if (!playback!!.shuffleAll(tracks.trackIdView(), source)) return@shuffle
        returnToPlayer()
    }

    val sliderPointers = remember { SliderPointers() }
    val inactivity = rememberMainPlayerInactivity(enabled = !drawerOpen && !settings.disableFade && !browsingOpen && !filterOpen && dialog == null && !collectionsOpen && infoRequest == null && !referencePreview, pointers = sliderPointers)
    val drawerTimeout = rememberBrowsingReturnInactivity(drawerOpen, suspended = false, pointers = sliderPointers) { drawerOpen = false }
    LaunchedEffect(drawerOpen) { if (drawerOpen) drawerTimeout.trackSelected() }
    val controlOpacity = if (dialog == null && !collectionsOpen && infoRequest == null && !referencePreview) inactivity.opacity else 1f

    val closeOptions: () -> Unit = {
        when {
            collectionNaming -> { collectionNaming = false; collectionDraft = "" }
            infoRequest != null -> {
                if (infoRequest?.returnTo == TrackInfoDestination.MAIN_PLAYER) optionsTarget = null
                infoRequest = null
            }
            optionsCollections -> optionsCollections = false
            else -> { optionsTarget = null; optionsOccurrence = null }
        }
    }
    val trackOptionsEntry = TrackOptionsEntry({ id ->
        browsingReturn.cancel()
        optionsOccurrence = null
        optionsTarget = id; optionsCollections = false; infoRequest = null
    }, optionsTarget != null, optionsCompleted)
    val returnHome by rememberUpdatedState<() -> Unit> {
        if (filterOpen) leaveFilter(true) else returnToPlayer()
    }
    val homeNavigation = remember { PlayerHomeNavigation { returnHome() } }
    val paneDestination = when {
        filterOpen -> PlayerPaneDestination(PlayerPaneRoot.BROWSER, browser = BrowserDestination("filter"))
        queueOpen -> PlayerPaneDestination(PlayerPaneRoot.QUEUE)
        browserStack.isNotEmpty() -> PlayerPaneDestination(PlayerPaneRoot.BROWSER, browser = browserStack.last())
        tracksOpen -> PlayerPaneDestination(PlayerPaneRoot.TRACKS)
        menuOpen -> PlayerPaneDestination(PlayerPaneRoot.MENU)
        collectionsOpen && !optionsCollections -> PlayerPaneDestination(PlayerPaneRoot.COLLECTIONS, collectionTrack = membershipTarget)
        else -> PlayerPaneDestination(PlayerPaneRoot.PLAYER)
    }
    val overlayDestination = if (filterOpen) null else {
        infoRequest?.let { PlayerOverlayDestination(it.trackId, info = it) }
            ?: optionsTarget?.let { PlayerOverlayDestination(it, collections = optionsCollections, occurrence = optionsOccurrence) }
    }
    val sourceOpacity by animateFloatAsState(if (overlayDestination == null) 1f else 0f,
        tween(PLAYER_PANE_FADE_DURATION_MS), label = "Source behind track panel")
    LaunchedEffect(activity?.homeActivation, owner.openPodcastBrowser) {
        if (activity?.consumeHomeActivation() == true) {
            if (filterOpen) drawerOpen = false else homeNavigation.returnToPlayer()
        }
        if (podcasts && owner.openPodcastBrowser) {
            returnToPlayer()
            navigate(BrowserDestination("podcast-browser"))
            owner.consumePodcastBrowserRequest()
        }
    }
    var appearanceDropdown by remember { mutableStateOf<AppearanceDropdown?>(null) }
    val appearanceDropdownHost = remember { { next: AppearanceDropdown? -> appearanceDropdown = next } }
    val browserTracks = if (fixture) demoBrowserTracks else playlistTracks
    val groups = remember(browserTracks) { BrowserGroups(browserTracks) }
    CompositionLocalProvider(LocalTrackOptions provides trackOptionsEntry, LocalPlayerHome provides homeNavigation,
        LocalAppearanceDropdownHost provides appearanceDropdownHost,
        LocalLibraryTracks provides browserTracks) {
        Box(Modifier.fillMaxSize().background(
            if (settings.backgroundType == BackgroundType.ALBUM_ART) settings.solidBackground.color else settings.background.color
        ).onGloballyPositioned { settingsShortcut.root = it }
            .observeCompletedTaps(settingsShortcut.open, onTap = settingsShortcut::dismissOutside)
            .observePlayerTouches(inactivity, sliderPointers)
            .observeBrowsingTouches(browsingReturn).observeBrowsingTouches(drawerTimeout).onPreviewKeyEvent { browsingReturn.interaction(); drawerTimeout.interaction(); false }) {
            if (podcasts) Image(painterResource(R.drawable.podcast_background), null,
                Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            else settings.background.gradientAsset?.let { asset ->
                Image(painterResource(asset), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            }
            if (!podcasts && settings.backgroundType == BackgroundType.ALBUM_ART) {
                AlbumArtBackground(albumArtBackground, blur = settings.blurAlbumArt,
                    visible = paneDestination.root in setOf(PlayerPaneRoot.PLAYER, PlayerPaneRoot.COLLECTIONS, PlayerPaneRoot.QUEUE))
            }
            PlayerPaneLayout(settings.rightHandDrive,
                if (appearanceDropdown != null) Modifier.clearAndSetSemantics {} else Modifier) {
                BoxWithConstraints(Modifier.fillMaxHeight().observeCompletedTaps(drawerMenuOpen) {
                    drawerMenuOpen = false
                }) {
                    val grid = PlayerGrid(maxWidth.value, maxHeight.value)
                    val artwork by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, selectedTrack?.artworkPath) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            selectedTrack?.artworkPath?.let { path ->
                                android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap()
                            }
                        }
                    }
                    val artworkSize = 416f
                    val artworkTop = if (podcasts) 236f else 185f
                    val artworkHeight = artwork?.let {
                        artworkSize * minOf(1f, it.height.toFloat() / it.width)
                    } ?: artworkSize
                    val visibleArtworkTop = artworkTop + (artworkSize - artworkHeight) / 2
                    val volumeTrackBottom = VOLUME_SLIDER_CENTER_Y + VOLUME_TRACK_HEIGHT / 2
                    val podcastPillCenterY = (volumeTrackBottom + visibleArtworkTop) / 2
                    MediaVolumeSlider(
                        volume, grid.place(283f, VOLUME_SLIDER_TOP, 434f, VOLUME_SLIDER_HEIGHT),
                        grid.scale, sliderPointers, onInteraction = browsingReturn::interaction
                    )
                    Box(Modifier.fillMaxSize().alpha(sourceOpacity)
                        .then(if (overlayDestination != null) Modifier.clearAndSetSemantics {} else Modifier)) {
                        PlayerPaneCrossfade(paneDestination) { displayed ->
                            val reportSearch: (Boolean) -> Unit = { visible ->
                                if (visible) { searchOwner = displayed; searchOpen = true }
                                else if (searchOwner == displayed) { searchOwner = null; searchOpen = false }
                            }
                            val reportEditing: (Boolean) -> Unit = { editing ->
                                if (editing) { editingOwner = displayed; playlistEditing = true }
                                else if (editingOwner == displayed) { editingOwner = null; playlistEditing = false }
                            }
                            Box(Modifier.fillMaxSize()) {
                                if (displayed.root == PlayerPaneRoot.QUEUE) {
                                    QueuePane(grid, queue, tracksById, playing, shuffle, queueScroll, browsingReturn,
                                        interactive = displayed == paneDestination && overlayDestination == null, onBack = goBack,
                                        onSelect = { id ->
                                            val occurrence = queue.entries.firstOrNull { it.id == id }
                                            if (!fixture) playback!!.selectOccurrence(id)
                                            else if (occurrence != null && available(occurrence.trackId)) {
                                                if (id != queue.currentId || queue.resumeAfterStop) position = 0f
                                                queue = queue.select(id); playing = true
                                                tracksById[occurrence.trackId]?.let(recordDemoStart)
                                            }
                                        }, onOptions = { entry ->
                                            browsingReturn.cancel(); optionsOccurrence = entry.id; optionsTarget = entry.trackId
                                        }, onReorder = { original, id, index -> queue = queue.reorder(original, id, index) })
                                } else if (displayed.root == PlayerPaneRoot.BROWSER) {
                                    val destination = displayed.browser!!
                                    artistStates.SaveableStateProvider(destination.copy(search = false)) {
                                        val playCollection: (List<TrackMenuEntry>, ShuffleCollection) -> Unit = { tracks, source ->
                                            val finishPlayingCollection = {
                                                browsingReturn.cancel()
                                                browserStack = arrayListOf()
                                                tracksOpen = false
                                                menuOpen = false
                                            }
                                            if (!fixture) {
                                                val selectedStack = browserStack
                                                playback!!.selectBrowserCollection(tracks, null, source) {
                                                    if (browserStack === selectedStack && optionsTarget == null &&
                                                        infoRequest == null && !queueOpen && !drawerOpen
                                                    ) finishPlayingCollection()
                                                }
                                            } else {
                                                shuffle = false
                                                val first = tracks.firstOrNull { it.available }
                                                queue = TrackQueue.fromTracks(tracks.map { it.id }, first?.id)
                                                playing = first != null
                                                position = 0f
                                                if (first != null) {
                                                    recordDemoStart(first)
                                                    finishPlayingCollection()
                                                }
                                            }
                                        }
                                        if (destination.page == "settings") {
                                            SettingsPane(grid, settings, updateSettings, goBack, settingsShortcut, settingsPreview, onLibrariesRemoved = {
                                                playing = false
                                                position = 0f
                                                queue = TrackQueue()
                                                // Stop transient state before awaiting durable reset; startup can replay the journal.
                                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    com.example.clocarmus.ui.startup.finishPendingLibraryReset(context)
                                                }
                                                settings = settings.copy(sources = emptySet(), exclusions = emptySet())
                                                playing = false
                                                position = 0f
                                                queue = TrackQueue()
                                                updatePlaylists(playlistLibrary.withoutMusic())
                                            })
                                        } else if (destination.page == "filter") {
                                            FolderFilterPane(grid, filterDraft, if (fixture) previewFolders else librarySnapshot.filterFolders,
                                                filterSaving, { filterDraftJson = it.encode() }, goBack)
                                        } else if (destination.page == "podcast-onboarding") {
                                            PodcastOnboarding(grid, goBack) { if (!fixture) podcastPicker() }
                                        } else if (destination.page == "podcast-browser") {
                                            PodcastBrowser(grid, podcastRecords, playback!!.podcastHistory!!, selectedTrackId,
                                                { position }, playing, displayed == paneDestination, when {
                                                    podcastUnavailable -> "Podcast directory unavailable"
                                                    librarySnapshot.summary.running || !librarySnapshot.ready -> "Scanning podcasts…"
                                                    else -> "Empty"
                                                }, goBack, { id, ids ->
                                                    val selectedStack = browserStack
                                                    playback.selectPodcastEpisode(ids, id) {
                                                        if (browserStack === selectedStack) returnToPlayer()
                                                    }
                                                }, playback::markPodcast)
                                        } else if (destination.page == "podcast-timestamps") {
                                            PodcastTimestamps(grid, selectedTrack?.takeIf { it.id == timestampEpisode }, playback!!.podcastHistory!!, { position },
                                                { position = it }, goBack, browsingReturn, reportEditing)
                                        } else if (destination.page == "folders") {
                                            FoldersPane(grid, destination.directory, foldersPreview, selectedTrackId, playing, browsingReturn,
                                                reportSearch, goBack,
                                                { directory -> browserStack = ArrayList(browserStack.dropLast(1) + BrowserDestination("folders", directory = directory)) },
                                                selectTrack, tree = settingsFolderTree, onSourceLost = { sourceId ->
                                                    if (sourceId != null && selectedTrackId?.let { demoFolderTree.source(it)?.id } == sourceId) playing = false
                                                })
                                        } else if (destination.page.startsWith("year-")) {
                                            YearsPane(grid, destination, selectedTrackId, playing, browsingReturn,
                                                reportSearch, goBack, navigate, selectTrack)
                                        } else if (destination.page.startsWith("genre-")) {
                                            GenresPane(grid, groups, destination, genresPreview, selectedTrackId, playing, browsingReturn,
                                                reportSearch, goBack, navigate, selectTrack, playCollection)
                                        } else if (destination.page.startsWith("playlist-")) {
                                            PlaylistsPane(grid, destination.playlistId, playlistLibrary, tracksById, selectedTrackId, playing,
                                                browsingReturn, updatePlaylists,
                                                { playlist, id, target ->
                                                    editPlaylists { it.movePlaylistTrack(playlist, id, target) }
                                                }, goBack,
                                                { navigate(BrowserDestination("playlist-detail", playlistId = it)) }, selectTrack,
                                                reportEditing, portablePlaylists, portableActions, selectPlaylistOccurrence,
                                                if (podcasts) null else { tracks, source -> shuffleTracks(tracks, source, null) })
                                        } else if (destination.page.startsWith("album-")) {
                                            AlbumsPane(grid, groups, destination, albumsPreview, selectedTrackId, playing, browsingReturn,
                                                reportSearch, goBack, navigate, selectTrack, playCollection)
                                        } else {
                                            ArtistsPane(grid, groups, destination, artistsPreview, selectedTrackId, playing,
                                                browsingReturn, onSearchVisibilityChanged = reportSearch, onBack = goBack,
                                                onArtist = { navigate(BrowserDestination("detail", artist = it, genre = destination.genre)) },
                                                onPage = { navigate(destination.copy(page = it)) },
                                                onSelectTrack = selectTrack, onPlayAll = playCollection,
                                                onAlbum = { navigate(BrowserDestination("album-options", album = it)) })
                                        }
                                    }
                                } else if (displayed.root == PlayerPaneRoot.TRACKS) {
                                    val source = remember(trackResults?.query) {
                                        ShuffleCollection(kind = "all", query = trackResults?.query.orEmpty())
                                    }
                                    TrackMenuPane(grid, visibleTracks, selectedTrackId, playing, trackScroll, trackQuery,
                                        onQuery = { trackQuery = it },
                                        onSearchVisibilityChanged = reportSearch,
                                        onSearchEdited = { browsingReturn.cancel() },
                                        onBack = goBack, onSelect = { selectTrack(it, visibleTracks, source) },
                                        onShuffleAll = if (trackResults?.canShuffle(requestedTrackQuery, trackSource) == true) ({
                                            shuffleTracks(visibleTracks, source, trackResults)
                                        }) else null,
                                        emptyMessage = if (!fixture && librarySnapshot.summary.running) "Scanning music…" else if (!fixture && sortedResults?.tracks.orEmpty().isEmpty() && !appliedFilter.enabled) "Add music folders in Settings" else "No matching tracks")
                                }
                                if (displayed.root == PlayerPaneRoot.MENU) {
                                    if (podcasts) PodcastModeMenu(grid, podcastPillCenterY, settingsShortcut, goBack,
                                        onPlaylists = { navigate(BrowserDestination("playlist-list")) },
                                        onExit = { owner.switchPodcastMode(false) })
                                    else MenuPane(grid, menuPage, { menuPage = it }, onBack = { browsingReturn.cancel(); menuOpen = false }, onDestination = {
                                        browsingReturn.interaction()
                                        if (it == "All tracks") tracksOpen = true
                                        else if (it == "Settings") { browsingReturn.cancel(); navigate(BrowserDestination("settings")) }
                                        else if (it == "Folders") navigate(BrowserDestination("folders"))
                                        else if (it == "Filter") openFilter()
                                        else if (it == "Artists") navigate(BrowserDestination("artists"))
                                        else if (it == "Years") navigate(BrowserDestination("year-list"))
                                        else if (it == "Genres") navigate(BrowserDestination("genre-list"))
                                        else if (it == "Albums") navigate(BrowserDestination("album-list"))
                                        else if (it == "Podcasts") {
                                            if (!fixture && podcastSource != null) owner.switchPodcastMode(true)
                                            else navigate(BrowserDestination("podcast-onboarding"))
                                        }
                                        else if (it == "Playlists") navigate(BrowserDestination("playlist-list"))
                                        else {
                                            dialog = it
                                        }
                                    })
                                }
                                if (displayed.root == PlayerPaneRoot.PLAYER || displayed.root == PlayerPaneRoot.COLLECTIONS ||
                                    displayed.browser?.page in setOf("podcast-browser", "podcast-timestamps")) {
                                    MenuButton(grid, controlOpacity) {
                                        if (podcasts) returnToPlayer()
                                        closeCollections(); menuPage = 0; menuOpen = true
                                    }
                                }
                            }
                            if (displayed.root == PlayerPaneRoot.PLAYER || displayed.root == PlayerPaneRoot.COLLECTIONS ||
                                displayed.browser?.page in setOf("podcast-browser", "podcast-timestamps")) {
                                val showsMembership = !collectionsOpen && selectedTrackId != null &&
                                    membership?.contains(selectedTrackId) == true
                                AssetButton("Manage playlists", when {
                                    collectionsOpen -> R.drawable.collections_playlist_button_toggle_on
                                    showsMembership -> R.drawable.collections_track_present_in_playlists
                                    else -> R.drawable.collections_playlist_button_toggle_off
                                }, grid, PLAYER_RIGHT_COLUMN_X, VOLUME_SLIDER_CENTER_Y,
                                    if (showsMembership) 109.2f else 131.25f,
                                    artworkScale = if (showsMembership) 1f else 0.9408f,
                                    state = if (collectionsOpen) "Expanded" else "Collapsed", opacity = controlOpacity,
                                    enabled = selectedTrack != null) {
                                    if (collectionsOpen) closeCollections() else {
                                        if (podcasts) returnToPlayer()
                                        collectionsTarget = selectedTrackId
                                    }
                                }
                            }
                            if (displayed.root == PlayerPaneRoot.PLAYER) {
                                val artworkPlacement = grid.place(292f, artworkTop, artworkSize, artworkSize)
                                if (artwork != null) Image(artwork!!, "Album artwork", artworkPlacement, contentScale = ContentScale.Fit)
                                else Image(painterResource(if (podcasts) R.drawable.podcast_no_album_art
                                    else R.drawable.player_no_album_art), "No album artwork",
                                    artworkPlacement, contentScale = ContentScale.Fit)
                                if (podcasts) {
                                    PodcastPill(grid, podcastPillCenterY)
                                    AssetButton("Podcast Browser", R.drawable.podcast_icon, grid,
                                        PLAYER_LEFT_COLUMN_X, 540f, 72f, opacity = controlOpacity) {
                                        navigate(BrowserDestination("podcast-browser"))
                                    }
                                    val timestamps = playback?.podcastHistory?.get(selectedTrack?.id)?.timestamps
                                    val timestampIcon = if (timestamps.isNullOrEmpty()) R.drawable.podcast_timestamp_icon
                                        else R.drawable.podcast_timestamp_icon_used
                                    AssetButton("Timestamps", timestampIcon, grid,
                                        PLAYER_RIGHT_COLUMN_X, 540f, 60f, opacity = controlOpacity, enabled = selectedTrack != null) {
                                        timestampEpisode = selectedTrackId
                                        navigate(BrowserDestination("podcast-timestamps"))
                                        browsingReturn.trackSelected()
                                    }
                                } else {
                                    AssetButton("Shuffle", if (shuffle) R.drawable.player_shuffle_active else R.drawable.player_shuffle_inactive,
                                        grid, PLAYER_RIGHT_COLUMN_X, PLAYER_REPEAT_SHUFFLE_Y, ACTIVE_PLAYBACK_TOGGLE_SIZE,
                                        if (shuffle) "On" else "Off", opacity = controlOpacity) {
                                        if (!fixture) playback!!.toggleShuffle() else {
                                            shuffle = !shuffle
                                            val head = queue.entries.take(queue.currentIndex + 1)
                                            val tail = queue.entries.drop(queue.currentIndex + 1)
                                            val scheduled = queue.scheduledIds.mapNotNull { id -> tail.find { it.id == id } }
                                            val rest = tail.filterNot { it.id in queue.scheduledIds }
                                            queue = queue.copy(entries = head + scheduled + if (shuffle) rest.shuffled() else rest)
                                        }
                                    }
                                    AssetButton("Repeat", when (repeat) {
                                        1 -> R.drawable.player_repeat_one_active
                                        2 -> R.drawable.player_repeat_active
                                        else -> R.drawable.player_repeat_inactive
                                    }, grid, PLAYER_LEFT_COLUMN_X, PLAYER_REPEAT_SHUFFLE_Y,
                                        if (repeat == 0) 78.3f else ACTIVE_PLAYBACK_TOGGLE_SIZE,
                                        when (repeat) { 1 -> "Repeat one"; 2 -> "Repeat all"; else -> "Off" },
                                        opacity = controlOpacity) { repeat = (repeat + 1) % 3 }
                                    AssetButton("Rewind 10 seconds", R.drawable.player_skip_10sec_backward, grid, PLAYER_LEFT_COLUMN_X, 396f, 85.5f, opacity = controlOpacity) { position = (position - 10).coerceAtLeast(0f) }
                                }
                                AssetButton("Queues", R.drawable.player_queue_button, grid, PLAYER_RIGHT_COLUMN_X, if (podcasts) 344f else 223f, 70f,
                                    opacity = controlOpacity) { queueOpen = true; menuOpen = true; browsingReturn.trackSelected() }
                                if (!podcasts) PlayerNotification(grid, appliedFilter.enabled, controlOpacity, openFilter)
                                AssetButton("Track info", R.drawable.player_info_icon, grid, PLAYER_LEFT_COLUMN_X, if (podcasts) 349f else 233f, 69f,
                                    opacity = controlOpacity, enabled = selectedTrackId != null) {
                                    browsingReturn.cancel()
                                    openInfo(TrackInfoRequest(selectedTrackId!!, TrackInfoDestination.MAIN_PLAYER))
                                }
                                PlayerLabel(selectedTitle ?: if (podcasts) "No episode selected" else if (fixture) "Superman" else "No track selected", grid.place(70f, if (podcasts) 677f else 623f, 860f, 72f), 54f * grid.scale, bold = true, marquee = true)
                                if (podcasts) {
                                    PlayerLabel(if (podcastUnavailable) "Podcast directory unavailable" else selectedTrack?.artist.orEmpty(),
                                        grid.place(75f, 750f, 850f, 65f), 44f * grid.scale, marquee = true)
                                } else {
                                    val playerArtist = selectedTrack?.artist?.ifBlank { "Unknown artist" }
                                    val playerYear = when {
                                        settings.hidePlayerYear -> null
                                        selectedTrack != null -> releaseYear(selectedTrack.year, selectedTrack.tags?.releaseDate) ?: UNKNOWN_YEAR
                                        fixture -> "2002"
                                        else -> null
                                    }
                                    PlayerMetadata(
                                        grid,
                                        artist = playerArtist ?: if (fixture) demoPlayerTrack.artist else "Unknown artist",
                                        album = selectedTrack?.album ?: if (fixture) demoPlayerTrack.album else "Unknown album",
                                        year = playerYear,
                                        onOpenArtist = playerArtist?.let { artist ->
                                            {
                                                browsingReturn.cancel()
                                                navigate(BrowserDestination("detail", artist = artist))
                                            }
                                        }
                                    )
                                }
                                PlayerSlider(if (duration != null) position / duration else 0f,
                                    { if (duration != null) position = it * duration },
                                    grid.place(87f, 966f, 831f, 87f), "Track position", grid.scale,
                                    enabled = seekable, gestureKey = queue.currentId to duration, pointers = sliderPointers,
                                    onPreview = { seekPreview = it })
                                PlayerLabel(formatPosition(displayedPosition.toInt()), grid.place(79f, 914f, 180f, 53f), 43f * grid.scale, alignment = Alignment.CenterStart)
                                PlayerLabel(
                                    formatPlayerDuration(durationSeconds, podcasts),
                                    if (podcasts) grid.place(661f, 914f, 260f, 53f) else grid.place(741f, 914f, 180f, 53f),
                                    43f * grid.scale, alignment = Alignment.CenterEnd
                                )
                            }
                            if (displayed.root == PlayerPaneRoot.COLLECTIONS) {
                                TrackCollectionsPopup(grid, membership, displayed.collectionTrack!!,
                                    onToggle = { id ->
                                        if (displayed.collectionTrack in tracksById) updatePlaylists(playlistLibrary.toggleMembership(id, displayed.collectionTrack, System.currentTimeMillis()))
                                        else Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
                                    }, onCreate = {
                                        if (displayed.collectionTrack in tracksById) { collectionDraft = ""; collectionNaming = true }
                                        else Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
                                    }, onClose = closeCollections, current = membership?.inputs == membershipInputs,
                                    portableActions = portableActions)
                            }
                        }
                    }
                    if (overlayDestination != null) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures {} }.clearAndSetSemantics {})
                    }
                    PlayerPaneCrossfade(overlayDestination) { overlay ->
                        overlay?.info?.let { request ->
                            val record = librarySnapshot.byId[request.trackId]
                            val filePath by produceState<String?>(record?.uri, record?.uri, record?.availability) {
                                value = record?.uri
                                record?.let { value = trackFilePath(context.contentResolver, it.uri) ?: it.uri }
                            }
                            TrackInfoPanel(grid, tracksById[request.trackId], infoScroll, closeOptions,
                                filename = record?.filename, filePath = filePath, fileSizeBytes = record?.size, podcasts = podcasts)
                        }
                        if (overlay != null && !overlay.collections && overlay.info == null) TrackOptionsPopup(grid,
                            tracksById[overlay.trackId], closeOptions,
                            onCollections = { optionsCollections = true }, onInfo = { openInfo(TrackInfoRequest(optionsTarget!!, TrackInfoDestination.TRACK_OPTIONS)) }, onSchedule = { stop ->
                                val target = tracksById[optionsTarget]?.takeIf { it.available }
                                if (target == null || (optionsOccurrence != null && queue.entries.none { it.id == optionsOccurrence }))
                                    Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
                                else {
                                    if (queue.current == null) { playing = false; position = 0f }
                                    queue = optionsOccurrence?.let { queue.scheduleOccurrence(it, stop) } ?: queue.schedule(target.id, stop)
                                    optionsCollections = false; optionsTarget = null; optionsOccurrence = null; optionsCompleted++
                                    Toast.makeText(context, if (!stop) "Will play next" else if (podcasts) "Will stop after this file" else "Will stop after this song", Toast.LENGTH_SHORT).show()
                                }
                            }, podcasts = podcasts, fromQueue = overlay.occurrence != null,
                            currentOccurrence = overlay.occurrence != null && overlay.occurrence == queue.currentId,
                            onAdd = {
                                val target = tracksById[optionsTarget]?.takeIf { it.available }
                                if (target != null) {
                                    if (queue.entries.isEmpty()) { playing = false; position = 0f }
                                    queue = queue.append(target.id)
                                    optionsTarget = null; optionsOccurrence = null; optionsCollections = false; optionsCompleted++
                                    Toast.makeText(context, "Added to queue", Toast.LENGTH_SHORT).show()
                                }
                            }, onRemove = {
                                val id = optionsOccurrence
                                if (id != null && queue.entries.any { it.id == id }) {
                                    val wasCurrent = id == queue.currentId
                                    queue = queue.remove(id, available)
                                    if (wasCurrent) {
                                        if (!podcasts) position = 0f
                                        if (queue.current == null) playing = false
                                        else if (playing) tracksById[queue.current?.trackId]?.let(recordDemoStart)
                                    }
                                    optionsTarget = null; optionsOccurrence = null; optionsCollections = false; optionsCompleted++
                                    Toast.makeText(context, "Removed from queue", Toast.LENGTH_SHORT).show()
                                }
                            })
                        if (overlay?.collections == true) PlayerBackButton(grid, closeOptions)
                        if (overlay?.collections == true) {
                            TrackCollectionsPopup(grid, membership, overlay.trackId,
                                onToggle = { id ->
                                    if (overlay.trackId in tracksById) updatePlaylists(playlistLibrary.toggleMembership(id, overlay.trackId, System.currentTimeMillis()))
                                    else Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
                                }, onCreate = {
                                    if (overlay.trackId in tracksById) { collectionDraft = ""; collectionNaming = true }
                                    else Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
                                }, onClose = closeCollections, current = membership?.inputs == membershipInputs,
                                portableActions = portableActions)
                        }
                    }
                    AssetButton(if (podcasts) "Rewind 10 seconds" else "Previous track",
                        if (podcasts) R.drawable.podcast_skip_10s_backwards else R.drawable.player_skip_back_new,
                        grid, if (podcasts) 227f else 157f, 1136f, if (podcasts) 94f else 74f,
                        pressedTint = PlaybackControlPressedColor) {
                        browsingReturn.interaction()
                        stepTrack(-1)
                    }
                    PlayPauseButton(grid, playing, podcasts) {
                        browsingReturn.interaction()
                        if (!fixture) {
                            if (playing) playback!!.pause() else playback!!.play()
                        } else if (playing) {
                            playing = false
                        } else {
                            val before = queue.currentId
                            val resumed = queue.resume(available)
                            queue = resumed.queue; playing = resumed.playing
                            if (queue.currentId != before) position = 0f
                            if (playing) tracksById[queue.current?.trackId]?.let(recordDemoStart)
                        }
                    }
                    AssetButton(if (podcasts) "Forward 30 seconds" else "Next track",
                        if (podcasts) R.drawable.podcast_skip_30s_forward else R.drawable.player_skip_next_new,
                        grid, if (podcasts) 787f else 842f, 1136f, if (podcasts) 94f else 74f,
                        pressedTint = PlaybackControlPressedColor) {
                        browsingReturn.interaction()
                        stepTrack(1)
                    }
                }
                BoxWithConstraints(Modifier.fillMaxHeight()) {
                    PlayerPaneCrossfade(drawerOpen) { open ->
                        if (open) key(drawerOpening) {
                            AppDrawer(
                                drawerApps, drawerMenuOpen, onMenuChanged = { drawerMenuOpen = it },
                                onPopupChanged = drawerTimeout::setSuspended,
                            ) { drawerOpen = false }
                        }
                        else {
                            ClockPane(referencePreview, Modifier.fillMaxSize(), settings)
                            if (launcher?.enabled == true) DrawerButton(PlayerGrid(maxWidth.value, maxHeight.value), false, controlOpacity) { drawerOpening++; drawerOpen = true }
                        }
                    }
                }
            }
            PlayerDivider(settings.divider, Modifier.align(Alignment.Center), playing, selectedTrackId != null)
            appearanceDropdown?.let { AppearanceDropdownOverlay(it) }
        }
        BackHandler(enabled = overlayDestination != null, onBack = closeOptions)
    }
    if (!filterOpen && collectionsOpen && collectionNaming) PlaylistNamePrompt(playlistLibrary, collectionDraft, { collectionDraft = it },
        onDismiss = { collectionNaming = false; collectionDraft = "" }, onConfirm = {
            val target = membershipTarget
            if (target != null && playlistTracks.any { it.id == target } && playlistLibrary.nameError(collectionDraft) == null) {
                updatePlaylists(playlistLibrary.createForTrack(collectionDraft, target, target, System.currentTimeMillis()))
                collectionNaming = false
                collectionDraft = ""
            } else if (playlistTracks.none { it.id == target }) {
                collectionNaming = false; collectionDraft = ""
                Toast.makeText(context, "Track unavailable", Toast.LENGTH_SHORT).show()
            }
        })
    dialog?.let { title ->
        AlertDialog(onDismissRequest = { dialog = null }, title = { Text(title) },
            text = { Text(when (title) {
                else -> "Your music library is empty. $title browsing is not available yet."
            }) },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } })
    }
}

private val demoBrowserTracks = demoLibraryTracks + demoPlayerTrack

@Composable
private fun PlayerMetadata(grid: PlayerGrid, artist: String, album: String, year: String?, onOpenArtist: (() -> Unit)?) {
    var pressed by remember { mutableStateOf(false) }
    val openArtist by rememberUpdatedState(onOpenArtist)
    val color = if (pressed && onOpenArtist != null) Color(0xff999999) else Color.White
    PlayerLabel(artist, grid.place(70f, 708f, 860f, 57f), 48f * grid.scale, color = color, marquee = true)
    PlayerLabel(album, grid.place(60f, 773f, 880f, 57f), 48f * grid.scale, color = color, marquee = true)
    year?.let { PlayerLabel(it, grid.place(70f, 838f, 860f, 57f), 48f * grid.scale, color = color) }

    if (onOpenArtist != null) {
        Box(grid.place(168f, 706f, 693f, 195f)
            .semantics {
                contentDescription = "Artist options"
                onLongClick(label = "Open artist options") {
                    openArtist?.invoke()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                        }
                    },
                    onLongPress = { openArtist?.invoke() }
                )
            })
    }
}

@Composable
private fun PlayerNotification(grid: PlayerGrid, filterEnabled: Boolean, opacity: Float, onOpenFilter: () -> Unit) {
    val x = PLAYER_RIGHT_COLUMN_X
    val y = 388f
    val iconSize = 54f
    if (filterEnabled) {
        AssetButton("Filter", R.drawable.folder_filter_filter_active_icon_main_player, grid,
            x, y, (iconSize * 1.2705f) / 0.8f, state = "On", opacity = opacity, onClick = onOpenFilter)
    } else {
        Image(painterResource(R.drawable.player_notifications_off), "Notifications off",
            grid.place(x - iconSize / 2, y - iconSize / 2, iconSize, iconSize).alpha(0.4f * opacity))
    }
}

@Composable
private fun PlayPauseButton(grid: PlayerGrid, playing: Boolean, podcasts: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.touchTarget(502f, 1136f, 145f)
        .semantics { contentDescription = if (playing) "Pause" else "Play" }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        val asset = when {
            podcasts && playing -> R.drawable.podcast_pause
            podcasts -> R.drawable.podcast_play
            playing && pressed -> R.drawable.player_pause_button01_pressed
            playing -> R.drawable.player_pause_button01
            pressed -> R.drawable.player_play_button01_pressed
            else -> R.drawable.player_play_button01
        }
        Image(painterResource(asset), null, Modifier.size((125f * grid.scale).dp),
            colorFilter = if (podcasts && pressed) ColorFilter.tint(PlaybackControlPressedColor) else null)
    }
}

@Composable
private fun MenuButton(grid: PlayerGrid, opacity: Float, onClick: () -> Unit) {
    val buttonWidth = PLAYER_NAVIGATION_BUTTON_SIZE
    // Keep the original Menu touch target height.
    val buttonHeight = buttonWidth * 5.576f / 12.7f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = grid.place(
            PLAYER_LEFT_COLUMN_X - buttonWidth / 2, PLAYER_NAVIGATION_CENTER_Y - buttonHeight / 2,
            buttonWidth, buttonHeight
        ).alpha(opacity)
            .semantics { contentDescription = "Menu" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painterResource(R.drawable.player_menu_button_new),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(0.5472f),
            contentScale = ContentScale.Fit,
            colorFilter = if (pressed) ColorFilter.tint(PlaybackControlPressedColor) else null
        )
    }
}

@Composable
internal fun AssetButton(label: String, @DrawableRes asset: Int, grid: PlayerGrid, cx: Float, cy: Float,
                        size: Float, state: String? = null, opacity: Float = 1f, @DrawableRes pressedAsset: Int? = null,
                        enabled: Boolean = true, artworkScale: Float = 1f, pressedTint: Color? = null,
                        onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(grid.touchTarget(cx, cy, size).alpha(opacity * if (enabled) 1f else 0.4f).semantics {
        contentDescription = label
        if (state != null) stateDescription = state
    }.clickable(interactionSource = interaction,
        indication = if (pressedAsset != null || pressedTint != null) null else androidx.compose.foundation.LocalIndication.current,
        role = Role.Button, enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Image(painterResource(if (pressed && pressedAsset != null) pressedAsset else asset), null,
            Modifier.size((size * grid.scale * 0.8f * artworkScale).dp), contentScale = ContentScale.Fit,
            colorFilter = if (pressed) pressedTint?.let { ColorFilter.tint(it) } else null)
    }
}

private fun playerTextStyle(size: Float, bold: Boolean = false) = TextStyle(
    color = Color.White, fontFamily = InterFontFamily,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontSize = size.sp, lineHeight = (size * 1.12f).sp, letterSpacing = 0.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

@Composable
internal fun PlayerLabel(text: String, modifier: Modifier, size: Float, alignment: Alignment = Alignment.Center, bold: Boolean = false, color: Color = Color.White, marquee: Boolean = false, maxLines: Int = 1) {
    Box(if (marquee) modifier.clipToBounds() else modifier, contentAlignment = alignment) {
        // A new title starts at its beginning with a fresh pause. Keep the marquee on
        // Text so it measures natural width inside the label's bounded viewport.
        key(text) {
            Text(text, modifier = if (marquee) Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 1500,
                repeatDelayMillis = 1500,
                spacing = MarqueeSpacing((size * 1.5f).dp),
                velocity = (size * 0.8f).dp
            ) else Modifier,
                style = playerTextStyle(size, bold).copy(color = color),
                textAlign = TextAlign.Center, maxLines = maxLines, softWrap = maxLines > 1,
                overflow = if (marquee) TextOverflow.Clip else TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ClockPane(referencePreview: Boolean, modifier: Modifier, settings: PlayerSettings) {
    if (settings.clockType == ClockType.ANALOG) {
        BoxWithConstraints(modifier) {
            val grid = PlayerGrid(maxWidth.value, maxHeight.value)
            Box(Modifier.fillMaxSize().offset(y = (-15f * grid.scale).dp)) {
                AnalogClock(settings.analogClock, grid, referencePreview)
            }
        }
        return
    }
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(referencePreview) {
        if (!referencePreview) while (true) { now = Date(); delay(1000) }
    }
    val day = if (referencePreview) "Friday" else SimpleDateFormat("EEEE", Locale.ENGLISH).format(now)
    val time = if (referencePreview) "10:30" else SimpleDateFormat(if (settings.twentyFourHour) "HH:mm" else "h:mm", Locale.ENGLISH).format(now)
    val period = if (settings.twentyFourHour) "" else if (referencePreview) "AM" else SimpleDateFormat("a", Locale.ENGLISH).format(now)
    val date = if (referencePreview) "30-01-2026" else SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(now)
    BoxWithConstraints(modifier) {
        val grid = PlayerGrid(maxWidth.value, maxHeight.value)
        if (settings.clock != ClockStyle.DEFAULT) {
            StyledClock(day, time, period, date, settings.clock, grid)
            return@BoxWithConstraints
        }
        PlayerLabel(day, grid.place(15f, 311f, 900f, 120f), 100f * grid.scale)
        BoxWithConstraints(grid.place(90f, 495f, 850f, 248f), contentAlignment = Alignment.Center) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val mainStyle = playerTextStyle(230f * grid.scale)
            val periodStyle = playerTextStyle(62f * grid.scale, bold = true)
            val gap = ((if (period.isEmpty()) 0f else 24f) * grid.scale).dp
            val naturalWidth = measurer.measure(time, mainStyle).size.width +
                measurer.measure(period, periodStyle).size.width + with(density) { gap.toPx() }
            val availableWidth = with(density) { maxWidth.toPx() }
            // Fit long times by changing font size uniformly, never by transforming glyphs.
            val fit = minOf(1f, availableWidth / naturalWidth)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(time, Modifier.alignByBaseline(), style = playerTextStyle(230f * grid.scale * fit), maxLines = 1)
                Spacer(Modifier.width(gap * fit))
                Text(period, Modifier.alignByBaseline(), style = playerTextStyle(62f * grid.scale * fit, bold = true), maxLines = 1)
            }
        }
        PlayerLabel(date, grid.place(15f, 800f, 900f, 120f), 100f * grid.scale)
    }
}

internal fun formatPlayerDuration(seconds: Int?, podcasts: Boolean): String = when {
    seconds == null -> "--:--"
    podcasts && seconds >= 3600 -> podcastTime(seconds)
    else -> formatPosition(seconds)
}

private fun formatPosition(seconds: Int): String =
    "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
