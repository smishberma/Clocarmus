package com.example.clocarmus.playback

import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import androidx.compose.runtime.*
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.library.Availability
import com.example.clocarmus.library.LibrarySnapshot
import com.example.clocarmus.library.openAudioAsset
import com.example.clocarmus.ui.player.*
import com.example.clocarmus.playback.shuffle.*
import com.example.clocarmus.ui.startup.OnboardingState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** One process session. Activities only edit these command states; the service hosts audio. */
internal interface PlaybackHost { fun publish() }

// Each playable occurrence needs space in the queue, shuffle state and durable checkpoint.
internal const val MAX_PORTABLE_PLAYLIST_QUEUE_SIZE = 25_000

internal class PlaybackController(
    private val app: Context,
    private val library: com.example.clocarmus.library.LocalLibrary = (app.applicationContext as ClocarmusApplication).library,
    private val shuffleGenerator: suspend (ShufflePreparationInput) -> List<QueueOccurrence> = ::prepareShuffle,
    val podcastHistory: PodcastHistory? = null,
    private val openAudio: (Uri) -> android.content.res.AssetFileDescriptor? = { openAudioAsset(app, it) }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    val podcasts get() = podcastHistory != null
    private val store = PlaybackStore(app, podcasts = podcasts)
    private var startupOccurrence: QueueOccurrence? = null
    private val startupEligible get() = startupOccurrence != null && startupOccurrence == queue.current
    private var autoplayPolicyEvaluated = false
    private var autoplayAttempt = false
    private var startupCancelled = false
    private var audiblePlayback = false
    private var loaded = false
    private val restorationReady = CompletableDeferred<Unit>()
    private var restoredSession = false
    private var restoring = false
    private var initialSelectionRequested = false
    private var initialSelectionCancelled = false
    private var initialSelectionJob: Job? = null
    private var shuffleAllJob: Job? = null
    private var collectionSelectionJob: Job? = null

    private fun cancelCollectionSelection() {
        collectionSelectionJob?.cancel()
        collectionSelectionJob = null
    }

    private fun cancelPendingPlaybackRequest(cancelSelection: Boolean = true) {
        if (cancelSelection) cancelCollectionSelection()
        initialSelectionCancelled = true
        initialSelectionJob?.cancel()
        shuffleAllJob?.cancel()
        shuffleAllJob = null
    }

    /** A process-only, one-shot handoff from successful setup; never an autoplay request. */
    fun initializeAfterOnboarding(configuration: OnboardingState, settledRecords: List<com.example.clocarmus.library.LibraryRecord>? = null) {
        if (initialSelectionRequested) return
        initialSelectionRequested = true
        if (initialSelectionCancelled || configuration.initialSelectionSkipped || configuration.folders.isEmpty()) return
        initialSelectionJob = scope.launch {
            restorationReady.await()
            if (restoredSession || queue.entries.isNotEmpty() || queue.current != null || playing) return@launch
            fun matches(other: OnboardingState) = !other.resetPending &&
                other.folders == configuration.folders && other.exclusions == configuration.exclusions
            val records = settledRecords ?: run {
                val (scan, currentConfiguration) = combine(library.completedScan, library.sourceConfiguration) { scan, current ->
                    scan to current
                }.first { (scan, current) ->
                    current != null && (!matches(current) || (scan != null && matches(scan.configuration)))
                }
                if (currentConfiguration == null || !matches(currentConfiguration) || scan == null) return@launch
                scan.records
            }
            // Sorting belongs off the owning/UI thread; any intervening command cancels this job.
            val ids = withContext(Dispatchers.Default) {
                records.filter { it.availability == Availability.AVAILABLE }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.track.title })
                    .map { it.id }
            }
            if (library.sourceConfiguration.value?.let(::matches) != true) return@launch
            val included = ids.filterNot(library.state.value.filteredOutIds::contains)
            if (included.isEmpty()) return@launch // Consumed even when a later import adds tracks.
            initialSelectionJob = null
            settingCollection = true
            bindCollection(ShuffleCollection(kind = "snapshot"), included)
            queue = TrackQueue.fromTracks(included, included.first())
            shuffleState.value = false
            orderingRequested = false
            freshSelection = false
            shuffleSuspended = true
            settingCollection = false
            position = 0f
            playing = false
            checkpoint()
            schedule()
        }
    }
    private var playAfterLoad = false
    private var orderingRequested = false
    private var shuffleSuspended = false
    private var shuffleBoundary = false
    private var remainderAdvancePending = false
    private var remainderAdvanceAutomatic = true
    private var remainderAdvanceTransport = false
    private var shuffleAdvanceTransport = false
    private var transportSelection = false
    var artworkSelection by mutableStateOf(ArtworkSelectionTiming())
        private set

    private fun selectQueue(next: TrackQueue, transport: Boolean) {
        transportSelection = transport
        try { queue = next } finally { transportSelection = false }
    }
    private var allowPausedAdvance = false
    private var lastAudible: String? = null
    private var generatedOrder = emptyList<String>()
    private var collection = ShuffleCollection(kind = "snapshot")
    private var retained = emptyList<String>()
    private var historicalOrder = emptyList<String>()
    private var sourceEntries = emptyList<QueueOccurrence>()
    private var collectionEpoch = 0L
    private var membershipJob: Job? = null
    private var membershipSnapshot: LibrarySnapshot? = null
    private var historyJob: Job? = null
    private var membershipReady = false
    private var historyReady = false
    private var historyFailure: Throwable? = null
    private val pendingHistories = mutableMapOf<String, ShuffleHistory>()
    private var generatedRevision = 0L
    private var historicalRevision = 0L
    private var freshSelection = false
    private var settingCollection = false
    private var keepOrderOnDisable = false
    private val historyWrites = Channel<Unit>(Channel.CONFLATED)
    private val shufflePreparation = ShufflePreparation(scope, shuffleGenerator) { schedule() }
    var preparingShuffle by mutableStateOf(false)
        private set
    internal val ready get() = loaded
    private var revision = 0L
    private var allowCheckpoint = true
    private var player: MediaPlayer? = null
    private var prepared = false
    private var engineOccurrence: String? = null
    private var pendingSeek = false
    private var seeking = false
    private var saveWarningShown = false
    private var newStart = true
    private var ended = false
    private var seekAfterFinish = false
    private var focus = false
    private var ducked = false
    private var focusGeneration = 0
    private var focusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var focusRequest: AudioFocusRequest? = null
    private val failed = mutableSetOf<String>()
    var host: PlaybackHost? = null
    var warning by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    fun dismissNotice() { notice = null }
    fun dismissWarning() { warning = null }

    private fun <T> command(initial: T, changed: (T, T) -> Unit = { _, _ -> }): MutableState<T> {
        val backing = mutableStateOf(initial)
        return object : MutableState<T> {
            override var value: T
                get() = backing.value
                set(next) {
                    if (!reporting && !restoring) cancelPendingPlaybackRequest(cancelSelection = false)
                    val old = backing.value
                    if (old == next) return
                    backing.value = next
                    if (reporting) return
                    changed(old, next)
                    allowCheckpoint = true
                    revision++
                    schedule()
                }
            override fun component1() = value
            override fun component2(): (T) -> Unit = { value = it }
        }
    }
    // External writes supersede a selection. Decoder and library updates can continue while it prepares.
    private fun <T> externalCommand(state: MutableState<T>, afterChange: () -> Unit = {}): MutableState<T> =
        object : MutableState<T> by state {
            override var value: T
                get() = state.value
                set(next) {
                    cancelCollectionSelection()
                    state.value = next
                    afterChange()
                }

            override fun component2(): (T) -> Unit = { value = it }
        }

    private val queueCommand = command(TrackQueue()) { old, next ->
        if (old.currentId != next.currentId || old.current?.trackId != next.current?.trackId) {
            seekAfterFinish = false
            if (!restoring) {
                cancelStartupAutoplay()
                savePodcastPosition(old.current?.trackId)
                if (podcasts) position = podcastHistory!![next.current?.trackId].resumePosition
            }
            audiblePlayback = false
            artworkSelection = ArtworkSelectionTiming(artworkSelection.revision + 1,
                if (transportSelection) SystemClock.elapsedRealtime() + ALBUM_ART_STABILITY_MS else 0)
        }
        invalidateShuffle()
        // A manual ordering/replacement supersedes pending ordering; cursor advances do not.
        if (old.entries != next.entries && next.scheduledIds.isEmpty()) orderingRequested = false
        if (old.currentId != next.currentId) { shuffleBoundary = false; remainderAdvancePending = false; allowPausedAdvance = false }
        if (old.currentId != next.currentId) { ended = false; failed.clear() }
        if (loaded && !settingCollection) {
            // Cursor moves share the immutable occurrence list.
            val replacesQueue = old.entries !== next.entries && next.entries.isNotEmpty() &&
                (old.entries.isEmpty() || run {
                    val previousIds = old.entries.mapTo(HashSet()) { it.id }
                    next.entries.none { it.id in previousIds }
                })
            if (replacesQueue) {
                bindCollection(ShuffleCollection(), next.originalEntries.map { it.trackId })
            } else if (collection.kind == "manual" && old.originalEntries != next.originalEntries) {
                retained = next.originalEntries.map { it.trackId }
                refreshCollection(library.state.value)
            }
        }
    }
    private val playingCommand = command(false) { _, next ->
        if (!next) {
            audiblePlayback = false
            shuffleSuspended = true; allowPausedAdvance = false; invalidateShuffle(); pauseEngine()
            savePodcastPosition()
        }
        else shuffleSuspended = false
    }
    private val positionCommand = command(0f) { _, _ ->
        pendingSeek = true; ended = false
        if (shuffleBoundary || remainderAdvancePending) {
            shuffleBoundary = false; remainderAdvancePending = false; invalidateShuffle()
        }
    }
    val shuffleState = command(false) { _, _ ->
        invalidateShuffle()
        if (loaded) {
            orderingRequested = !keepOrderOnDisable
            freshSelection = false
            shuffleSuspended = false
        }
    }
    val queueState = externalCommand(queueCommand)
    val playingState = externalCommand(playingCommand)
    val positionState = externalCommand(positionCommand) {
        // An explicit seek chooses a replay point without changing listening status until audio starts.
        if (podcastHistory?.get(queue.current?.trackId)?.status == PodcastStatus.Finished) {
            seekAfterFinish = true
            ended = false
            if (queue.resumeAfterStop) queue = queue.copy(resumeAfterStop = false)
            schedule()
        }
        savePodcastPosition()
    }
    val repeatState = command(0) { _, _ -> invalidateShuffle() }
    private var queue by queueCommand
    private var playing by playingCommand
    private var position by positionCommand
    private val available: (String) -> Boolean = { id -> library.state.value.tracksById[id]?.available == true }
    private data class PendingCheckpoint(val generation: Long, val checkpoint: PlaybackCheckpoint)
    private val writeGeneration = AtomicLong()
    private val writeMutex = Mutex()
    private val writes = Channel<PendingCheckpoint>(Channel.CONFLATED)
    private val reconcile = Runnable { if (loaded) { reconcileShuffle(); reconcileEngine(); checkpoint(); host?.publish() } }
    private fun schedule() { handler.removeCallbacks(reconcile); handler.post(reconcile) }

    init {
        scope.launch {
            val initialRevision = revision
            val saved = withContext(Dispatchers.IO) { runCatching {
                store.load() ?: if (podcasts) null else loadDemoSession(app.getSharedPreferences("demo-session", 0))
                    ?.takeIf { it.queue.entries.all { entry -> entry.trackId.startsWith("local:") } }
                    ?.let { PlaybackCheckpoint(it) }
            } }
            podcastHistory?.let { it.initialize(withContext(Dispatchers.IO) { it.readFromDisk() }) }
            restoredSession = saved.isFailure || saved.getOrNull() != null
            if (revision == initialRevision) {
                restoring = true
                saved.getOrNull()?.let {
                    queue = it.session.queue; position = it.session.position
                    shuffleState.value = it.session.shuffle; repeatState.value = it.session.repeat
                    ended = it.ended
                    seekAfterFinish = podcasts && it.seekAfterFinish
                    if (it.wasPlaying && !ended && !queue.resumeAfterStop && !store.recovered && !startupCancelled) {
                        startupOccurrence = queue.current
                    }
                    shuffleBoundary = it.waitingForShuffle
                    remainderAdvancePending = it.waitingForRemainder
                    remainderAdvanceAutomatic = it.automaticRemainderAdvance
                    shuffleSuspended = true // Restoration neither prepares nor activates a new pass.
                    val metadata = it.shuffleSession
                    lastAudible = metadata?.lastAudible
                    bindCollection(metadata?.collection ?: ShuffleCollection(kind = "snapshot"),
                        metadata?.retained ?: it.session.queue.originalEntries.map { entry -> entry.trackId })
                    generatedOrder = metadata?.generated ?: emptyList()
                    generatedRevision = metadata?.historyRevision ?: 0
                    orderingRequested = metadata?.pendingRemainder ?: false
                    freshSelection = metadata?.freshSelection ?: false
                }
                restoring = false
                if (store.recovered) warning = "Playback was restored paused from the last valid recovery checkpoint."
                if (saved.isFailure) warning = "Saved playback could not be read. The player was restored empty and paused."
            }
            allowCheckpoint = saved.isSuccess || revision != initialRevision
            loaded = true
            val snapshot = library.state.value
            applyFolderFilter(snapshot.filteredOutIds)
            reconcileUnavailableCurrent(snapshot)
            restorationReady.complete(Unit)
            // A corrupt snapshot must remain available for diagnosis until a real command changes state.
            if (saved.isSuccess) schedule()
            if (playAfterLoad) { playAfterLoad = false; play() }
            for (snapshot in writes) {
                var candidate = snapshot
                var delayMs = 1000L
                while (true) {
                    val result = withContext(Dispatchers.IO) { runCatching {
                        writeMutex.withLock {
                            if (candidate.generation == writeGeneration.get()) store.save(candidate.checkpoint)
                        }
                    } }
                    if (result.isSuccess) break
                    if (!saveWarningShown) {
                        saveWarningShown = true
                        warning = "Playback progress could not be saved. Free storage; saving will retry."
                    }
                    delay(delayMs)
                    delayMs = (delayMs * 2).coerceAtMost(30_000)
                    writes.tryReceive().getOrNull()?.let { candidate = it }
                }
            }
        }
        scope.launch {
            var previousSnapshot: LibrarySnapshot? = null
            library.state.collect { snapshot ->
                val previous = previousSnapshot
                previousSnapshot = snapshot
                if (previous?.filteredOutIds != snapshot.filteredOutIds) applyFolderFilter(snapshot.filteredOutIds)
                if (previous == null || !collection.sharesMembershipInputs(previous, snapshot)) refreshCollection(snapshot)
                if (previous != null && previous.ready == snapshot.ready && previous.sharesTrackInputsWith(snapshot)) {
                    return@collect
                }
                if (queue.entries.any { occurrence ->
                    val id = occurrence.trackId
                    (previous?.tracksById?.get(id)?.available == true) != (snapshot.tracksById[id]?.available == true)
                }) {
                    invalidateShuffle()
                    schedule()
                }
                val currentId = queue.current?.trackId
                val previousTrack = previous?.tracksById?.get(currentId)
                reconcileUnavailableCurrent(snapshot, previouslyAvailable = previousTrack?.available == true)
                if (previousTrack != snapshot.tracksById[queue.current?.trackId]) host?.publish()
            }
        }
        scope.launch {
            for (signal in historyWrites) {
                while (pendingHistories.isNotEmpty()) {
                    val key = pendingHistories.keys.first()
                    var record = checkNotNull(pendingHistories[key])
                    val generation = writeGeneration.get()
                    var retry = 1000L
                    while (generation == writeGeneration.get()) {
                        val saving = record
                        val saved = withContext(Dispatchers.IO) { runCatching {
                            writeMutex.withLock { if (generation == writeGeneration.get()) store.saveHistory(key, saving.order, saving.revision) }
                        } }
                        if (saved.isSuccess) {
                            if (pendingHistories[key] === saving) pendingHistories.remove(key)
                            break
                        }
                        if (!saveWarningShown) { saveWarningShown = true; warning = "Shuffle history could not be saved. Saving will retry." }
                        delay(retry); retry = (retry * 2).coerceAtMost(30_000)
                        record = pendingHistories[key] ?: break
                    }
                }
            }
        }
        scope.launch {
            var ticks = 0
            while (true) {
                delay(250)
                val engine = player
                if (prepared && engine != null && !pendingSeek && !seeking) {
                    val seconds = runCatching { engine.currentPosition / 1000f }.getOrNull()
                    if (seconds != null) {
                        // Updating the cursor must not turn a progress tick into a seek command.
                        positionStateInternal(seconds)
                    }
                }
                if (++ticks % 20 == 0 && playing) { savePodcastPosition(); checkpoint(); host?.publish() }
            }
        }
    }

    // Suppress command side effects when publishing decoder progress.
    private var reporting = false
    private fun positionStateInternal(seconds: Float) {
        reporting = true
        position = seconds
        reporting = false
    }
    private fun savePodcastPosition(id: String? = queue.current?.trackId) {
        podcastHistory?.savePosition(id, position)
    }

    private fun checkpoint() {
        if (loaded && allowCheckpoint && !reporting) writes.trySend(PendingCheckpoint(writeGeneration.get(), PlaybackCheckpoint(DemoSession(queue, position, shuffleState.value, repeatState.value), ended, shuffleBoundary,
            ShuffleSession(collection, retained, generatedOrder, lastAudible, orderingRequested, freshSelection, generatedRevision), remainderAdvancePending, remainderAdvanceAutomatic,
            wasPlaying = audiblePlayback || startupEligible, seekAfterFinish = seekAfterFinish)))
    }

    private fun applyFolderFilter(excluded: Set<String>) {
        val next = queue.excludingTracks(excluded, available)
        if (next == queue) return
        val changedCurrent = next.currentId != queue.currentId
        queue = next
        orderingRequested = false
        freshSelection = false
        if (changedCurrent) {
            releaseEngine()
            position = 0f
            if (next.current == null) playing = false
        }
        checkpoint()
    }

    private fun reconcileUnavailableCurrent(snapshot: LibrarySnapshot, previouslyAvailable: Boolean = false) {
        val id = queue.current?.trackId ?: return
        if (!snapshot.ready || snapshot.tracksById[id]?.available == true) return
        if (playing || previouslyAvailable) playing = false // Reconnection always needs an explicit Play.
        if (!podcasts && id !in snapshot.byId) {
            queue = queue.copy(currentId = null, stopAfterId = null, resumeAfterStop = false)
            position = 0f
        }
    }

    /** Capture the displayed collection, keeping the current session alive until the replacement is ready. */
    fun selectBrowserCollection(
        tracks: List<TrackMenuEntry>, requestedId: String?, source: ShuffleCollection,
        onSelected: () -> Unit
    ) {
        startCollectionSelection(source, forceOriginalOrder = requestedId == null, onSelected) { snapshot, shuffled ->
            val selected = if (requestedId == null) tracks.firstOrNull { it.available }
                else playableTrack(tracks, requestedId)
            selected?.let { prepareSelectedQueue(tracks.map { track -> track.id }, it.id, snapshot, shuffled) }
        }
    }

    fun selectCollection(ids: List<String>, selected: String, source: ShuffleCollection = ShuffleCollection()): Job =
        startCollectionSelection(source) { snapshot, shuffled ->
            prepareSelectedQueue(ids, selected, snapshot, shuffled)
        }

    fun selectPodcastEpisode(ids: List<String>, episode: String, onSelected: () -> Unit) {
        startCollectionSelection(ShuffleCollection(kind = "snapshot"), onSelected = onSelected) { snapshot, _ ->
            prepareSelectedQueue(ids, episode, snapshot, shuffled = false)
        }
    }

    fun selectPlaylistOccurrence(
        ids: List<String>, index: Int, source: ShuffleCollection, onSelected: () -> Unit
    ) {
        if (!canQueuePortablePlaylist(ids.size)) return
        startCollectionSelection(source, onSelected = onSelected) { snapshot, shuffled ->
            prepareSelectedQueue(ids, ids[index], snapshot, shuffled, index)
        }
    }

    private class SelectedQueue(val ids: List<String>, val queue: TrackQueue)

    private fun prepareSelectedQueue(
        ids: List<String>, selected: String, snapshot: LibrarySnapshot, shuffled: Boolean,
        selectedIndex: Int = ids.indexOf(selected)
    ): SelectedQueue? {
        if (snapshot.tracksById[selected]?.available != true) return null
        val included = ids.filterNot(snapshot.filteredOutIds::contains)
        if (selectedIndex !in ids.indices) return null
        val includedIndex = if (included.size == ids.size) selectedIndex else
            (0 until selectedIndex).count { ids[it] !in snapshot.filteredOutIds }
        if (!shuffled) {
            val queue = TrackQueue.fromTrackIndex(included, includedIndex)
            return if (queue.current == null) null else SelectedQueue(included, queue)
        }
        val originals = TrackQueue.occurrences(included)
        val current = originals.getOrNull(includedIndex) ?: return null
        // Pin the requested occurrence while the shuffle worker prepares the remainder.
        val entries = buildList {
            add(current)
            originals.forEach {
                if (it.id != current.id && snapshot.tracksById[it.trackId]?.available == true) add(it)
            }
        }
        return SelectedQueue(included, TrackQueue(entries, current.id, originalEntries = originals))
    }

    private fun startCollectionSelection(
        source: ShuffleCollection, forceOriginalOrder: Boolean = false,
        onSelected: () -> Unit = {}, prepare: (LibrarySnapshot, Boolean) -> SelectedQueue?
    ): Job {
        cancelPendingPlaybackRequest()
        cancelStartupAutoplay()
        val originalOrder = forceOriginalOrder || podcasts
        val job = scope.launch {
            try {
                restorationReady.await()
                while (true) {
                    val snapshot = library.state.value
                    val shuffled = shuffleState.value && !originalOrder
                    val selected = withContext(Dispatchers.Default) { prepare(snapshot, shuffled) }
                    if (!snapshot.sharesTrackInputsWith(library.state.value) ||
                        shuffled != (shuffleState.value && !originalOrder)) continue
                    if (selected == null) {
                        notice = "Track unavailable"
                        return@launch
                    }

                    artworkSelection = ArtworkSelectionTiming(artworkSelection.revision + 1)
                    settingCollection = true
                    try {
                        bindCollection(source, selected.ids)
                        if (originalOrder) shuffleState.value = false
                        shuffleBoundary = false
                        remainderAdvancePending = false
                        queue = selected.queue
                    } finally {
                        settingCollection = false
                    }
                    orderingRequested = shuffled
                    freshSelection = true
                    shuffleSuspended = false
                    position = selectionPosition(queue.current?.trackId)
                    playing = true
                    schedule()
                    onSelected()
                    return@launch
                }
            } finally {
                if (collectionSelectionJob === currentCoroutineContext()[Job]) collectionSelectionJob = null
            }
        }
        collectionSelectionJob = job
        return job
    }

    private data class ShuffleAllMembership(val trackIds: List<String>, val available: Set<String>)

    private fun shuffleAllMembership(
        snapshot: LibrarySnapshot, ids: List<String>, query: String, results: TrackBrowserResults? = null
    ): ShuffleAllMembership {
        val matched = results?.takeIf { it.canShuffle(query, snapshot.tracks) }?.tracks
        val members = ArrayList<String>(ids.size)
        val available = HashSet<String>()
        for (index in ids.indices) {
            val track = if (matched != null) matched[index] else {
                val latest = snapshot.tracksById[ids[index]] ?: continue
                if (!latest.title.contains(query, ignoreCase = true)) continue
                latest
            }
            members.add(track.id)
            if (track.available) available.add(track.id)
        }
        return ShuffleAllMembership(members, available)
    }

    fun shuffleAll(results: TrackBrowserResults, source: ShuffleCollection) {
        startShuffleAll(results.trackIds, source, results)
    }

    fun shuffleAll(ids: List<String>, source: ShuffleCollection): Boolean {
        if (source.kind == "snapshot" && !canQueuePortablePlaylist(ids.size)) return false
        startShuffleAll(ids, source, null)
        return true
    }

    private fun canQueuePortablePlaylist(size: Int): Boolean {
        if (size <= MAX_PORTABLE_PLAYLIST_QUEUE_SIZE) return true
        notice = "This playlist has more than 25,000 playable entries. Split it into smaller playlists to play it."
        return false
    }

    /** Start a complete generated pass, with no user-selected opening. */
    private fun startShuffleAll(ids: List<String>, source: ShuffleCollection, results: TrackBrowserResults?) {
        cancelCollectionSelection()
        val current = library.state.value
        fun playable(id: String) = current.tracksById[id]?.let { it.available && it.title.contains(source.query, true) } == true
        if (results?.canShuffle(source.query, current.tracks) != true &&
            results?.firstPlayableId?.let(::playable) != true && ids.none(::playable)) {
            notice = "No available tracks in this collection."
            return
        }
        pause()
        shuffleAllJob = scope.launch {
            try {
                restorationReady.await()
                val key = source.key
                val history = pendingHistories[key]
                    ?: if (key == collection.key && generatedRevision > 0) ShuffleHistory(generatedOrder, generatedRevision)
                    else withContext(Dispatchers.IO) { writeMutex.withLock { store.loadHistoryRecord(key) } }
                val audible = lastAudible
                var snapshot = library.state.value
                var membership = withContext(Dispatchers.Default) {
                    shuffleAllMembership(snapshot, ids, source.query, results)
                }
                prepare@ while (true) {
                    val input = withContext(Dispatchers.Default) {
                        ShufflePreparationInput(TrackQueue(), ShufflePreparationKind.PASS, membership.available,
                            history.order, audible, TrackQueue.occurrences(membership.trackIds))
                    }
                    val entries = if (input.available.isEmpty()) emptyList() else shuffleGenerator(input)
                    currentCoroutineContext().ensureActive()
                    val order = withContext(Dispatchers.Default) { entries.map { it.trackId } }
                    while (true) {
                        val latest = library.state.value
                        if (snapshot.sharesTrackInputsWith(latest)) break
                        // Keep the sampled pass when only unrelated library data changed.
                        val changed = withContext(Dispatchers.Default) {
                            shuffleAllMembership(latest, ids, source.query).takeUnless { it == membership }
                        }
                        if (!latest.sharesTrackInputsWith(library.state.value)) continue
                        snapshot = latest
                        if (changed != null) {
                            membership = changed
                            continue@prepare
                        }
                        break
                    }
                    if (entries.isEmpty()) {
                        notice = "No available tracks in this collection."
                        return@launch
                    }
                    if (pendingHistories.size >= 8 && key !in pendingHistories) {
                        notice = "Shuffle history storage is unavailable. Free storage and try again."
                        return@launch
                    }
                    shuffleAllJob = null
                    val originals = input.sourceEntries
                    settingCollection = true
                    bindCollection(source, membership.trackIds, history)
                    shuffleState.value = true
                    queue = TrackQueue(entries, entries.first().id, originalEntries = originals)
                    settingCollection = false
                    orderingRequested = false
                    commitGeneratedOrder(order)
                    position = 0f
                    shuffleSuspended = false
                    playing = true
                    schedule()
                    return@launch
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                notice = "Shuffle could not be prepared. The current queue was kept."
            } finally {
                if (shuffleAllJob === currentCoroutineContext()[Job]) shuffleAllJob = null
            }
        }
    }

    private fun bindCollection(source: ShuffleCollection, snapshot: List<String>, history: ShuffleHistory? = null) {
        collectionEpoch++
        collection = source
        retained = snapshot
        sourceEntries = emptyList()
        historicalOrder = emptyList()
        historyReady = false
        historyFailure = null
        membershipReady = false
        generatedOrder = emptyList()
        generatedRevision = 0
        historicalRevision = 0
        invalidateShuffle()
        if (podcasts) return
        val epoch = collectionEpoch
        historyJob?.cancel()
        val pending = history ?: pendingHistories[source.key]
        historyJob = scope.launch {
            val result = if (pending != null) Result.success(pending) else
                withContext(Dispatchers.IO) { runCatching { writeMutex.withLock { store.loadHistoryRecord(source.key) } } }
            if (epoch != collectionEpoch) return@launch
            val recoveredHistory = result.isFailure && generatedOrder.isNotEmpty() && generatedRevision > 0
            val usable = if (recoveredHistory) {
                warning = "Shuffle history was recovered from the saved active session."
                enqueueHistory()
                Result.success(ShuffleHistory(generatedOrder, generatedRevision))
            } else result
            usable.onSuccess {
                historicalOrder = it.order
                historicalRevision = it.revision
                // A committed active checkpoint can outlive an interrupted history write.
                if (generatedOrder.isNotEmpty() && generatedRevision > historicalRevision) {
                    historicalOrder = generatedOrder
                    historicalRevision = generatedRevision
                    enqueueHistory()
                }
            }
                .onFailure { warning = "Saved shuffle history could not be read. Shuffle is unavailable for this collection." }
            historyReady = usable.isSuccess
            historyFailure = usable.exceptionOrNull()
            schedule()
        }
        refreshCollection(library.state.value)
    }

    private fun refreshCollection(snapshot: LibrarySnapshot) {
        membershipJob?.cancel()
        membershipSnapshot = null
        membershipReady = false
        if (!snapshot.ready || podcasts) return
        // All Tracks already has its current pass. Resolve the live library only for Repeat All.
        if (collection.kind == "all") {
            if (shuffleState.value && repeatState.value == 2) schedule()
            return
        }
        resolveMembership(snapshot)
    }

    private fun resolveMembership(snapshot: LibrarySnapshot) {
        val epoch = collectionEpoch
        val source = collection
        val fallback = retained
        val previous = sourceEntries
        membershipSnapshot = snapshot
        membershipJob = scope.launch {
            val preparedEntries = withContext(Dispatchers.Default) {
                val ids = source.resolve(snapshot, fallback, eligibleOnly = false)
                currentCoroutineContext().ensureActive()
                if (ids.size == previous.size && ids.indices.all { ids[it] == previous[it].trackId }) null
                else TrackQueue.occurrences(ids)
            }
            val latest = library.state.value
            if (epoch != collectionEpoch || !source.sharesMembershipInputs(snapshot, latest)) return@launch
            membershipSnapshot = latest
            if (preparedEntries != null) {
                sourceEntries = preparedEntries
                if (!orderingRequested) invalidateShuffle()
            }
            membershipReady = true
            schedule()
        }
    }

    private fun commitGeneratedOrder(order: List<String>) {
        generatedOrder = order
        generatedRevision = maxOf(System.currentTimeMillis(), historicalRevision + 1, generatedRevision + 1)
        historicalOrder = generatedOrder
        historicalRevision = generatedRevision
        freshSelection = false
        enqueueHistory()
    }

    private fun enqueueHistory() {
        pendingHistories[collection.key] = ShuffleHistory(generatedOrder, generatedRevision)
        historyWrites.trySend(Unit)
    }

    fun toggleShuffle() { shuffleState.value = !shuffleState.value }

    private fun invalidateShuffle() {
        shufflePreparation.invalidate()
        preparingShuffle = false
    }

    private fun disableFailedShuffle() {
        orderingRequested = false
        invalidateShuffle()
        keepOrderOnDisable = true
        try { shuffleState.value = false } finally { keepOrderOnDisable = false }
        if (remainderAdvancePending) pause()
    }

    private fun reconcileShuffle() {
        if (remainderAdvancePending && !shuffleSuspended && !orderingRequested && (playing || allowPausedAdvance)) {
            finishRemainderAdvance()
        }
        if (!shuffleState.value && !orderingRequested) {
            // Turning shuffle off while waiting at a boundary resumes the ordinary repeat path.
            if (shuffleBoundary && !shuffleSuspended && (playing || allowPausedAdvance)) {
                shuffleBoundary = false
                val first = queue.entries.firstOrNull { available(it.trackId) }
                if (first == null) playing = false
                else { selectQueue(queue.copy(currentId = first.id, resumeAfterStop = false, scheduledIds = emptyList(),
                    consumedIds = emptySet(), replayIds = emptySet()), shuffleAdvanceTransport); position = 0f }
            }
            return
        }
        if (shuffleSuspended || queue.current == null) return
        if (!orderingRequested && (repeatState.value != 2 || (!playing && !shuffleBoundary))) {
            preparingShuffle = false
            if (shuffleBoundary) { shuffleBoundary = false; playing = false; ended = true }
            return
        }
        val kind = if (orderingRequested) {
            if (shuffleState.value) ShufflePreparationKind.REMAINDER else ShufflePreparationKind.ORIGINAL
        } else ShufflePreparationKind.PASS
        if (kind != ShufflePreparationKind.ORIGINAL && !historyReady && historyFailure != null) {
            if (orderingRequested) {
                disableFailedShuffle()
                notice = "Shuffle history could not be read. The current queue was kept."
            } else if (shuffleBoundary) {
                pause()
                notice = "Shuffle history could not be read. Playback remains paused."
            }
            return
        }
        if (kind == ShufflePreparationKind.PASS) {
            val snapshot = library.state.value
            val current = membershipSnapshot?.let { collection.sharesMembershipInputs(it, snapshot) } == true
            if (!membershipReady || !current) {
                if (snapshot.ready && (!current || membershipJob?.isActive != true)) {
                    membershipJob?.cancel()
                    membershipReady = false
                    resolveMembership(snapshot)
                }
                preparingShuffle = true
                return
            }
        }
        if (kind != ShufflePreparationKind.ORIGINAL && !historyReady) { preparingShuffle = true; return }
        val original = kind == ShufflePreparationKind.ORIGINAL
        val scopeIds = if (original) emptySet() else
            (if (kind == ShufflePreparationKind.PASS) queue.entries + sourceEntries else queue.entries).mapTo(HashSet()) { it.trackId }
        val input = ShufflePreparationInput(queue, kind,
            scopeIds.filterTo(HashSet(), available),
            if (original || (kind == ShufflePreparationKind.REMAINDER && !freshSelection)) emptyList() else historicalOrder,
            if (kind == ShufflePreparationKind.PASS) lastAudible else null,
            if (kind == ShufflePreparationKind.PASS) sourceEntries else queue.originalEntries,
            kind == ShufflePreparationKind.REMAINDER && freshSelection)
        shufflePreparation.prepare(input)
        preparingShuffle = shufflePreparation.result == null && shufflePreparation.failure == null
        if (shufflePreparation.failure != null) {
            preparingShuffle = false
            if (kind != ShufflePreparationKind.PASS) {
                orderingRequested = false
                disableFailedShuffle()
                notice = "Shuffle could not be prepared. The current queue was kept."
            } else if (shuffleBoundary) {
                shuffleSuspended = true
                playing = false
                notice = "The next shuffled pass could not be prepared. Press Play to retry."
            }
            return
        }
        val entries = shufflePreparation.result ?: return
        if (kind != ShufflePreparationKind.ORIGINAL && (kind == ShufflePreparationKind.REMAINDER || shuffleBoundary) &&
            (kind == ShufflePreparationKind.PASS || generatedOrder.isEmpty()) && pendingHistories.size >= 8 && collection.key !in pendingHistories) {
            if (kind == ShufflePreparationKind.REMAINDER) disableFailedShuffle() else pause()
            notice = "Shuffle history storage is unavailable. Free storage and try again."
            return
        }
        if (kind != ShufflePreparationKind.PASS) {
            orderingRequested = false
            if (kind == ShufflePreparationKind.REMAINDER && generatedOrder.isEmpty()) commitGeneratedOrder(entries.map { it.trackId })
            queue = queue.copy(entries = entries)
            invalidateShuffle()
            if (remainderAdvancePending && (playing || allowPausedAdvance)) {
                finishRemainderAdvance()
            }
            schedule()
        } else if (shuffleBoundary && !shuffleSuspended && (playing || allowPausedAdvance)) {
            shuffleBoundary = false
            if (entries.isEmpty()) {
                settingCollection = true
                queue = TrackQueue(originalEntries = sourceEntries)
                settingCollection = false
                playing = false
                ended = true
                notice = "No available tracks remain in this collection."
            } else {
                commitGeneratedOrder(entries.map { it.trackId })
                if (collection.kind !in setOf("manual", "snapshot")) retained = sourceEntries.map { it.trackId }
                settingCollection = true
                selectQueue(TrackQueue(entries = entries, currentId = entries.first().id, originalEntries = sourceEntries), shuffleAdvanceTransport)
                settingCollection = false
                position = 0f
                ended = false
                releaseEngine()
                invalidateShuffle()
                schedule()
            }
        }
    }

    private fun finishRemainderAdvance() {
        remainderAdvancePending = false
        if (queue.currentId == queue.stopAfterId ||
            (remainderAdvanceAutomatic && repeatState.value == 1 && queue.scheduledIds.isEmpty())) {
            val result = queue.complete(repeatState.value, available)
            queue = result.queue
            if (!result.playing) { playing = false; ended = !queue.resumeAfterStop }
            else { position = 0f; releaseEngine() }
            schedule()
        } else advance(1, transport = remainderAdvanceTransport)
    }

    private fun waitForShufflePass(transport: Boolean = false) {
        shuffleAdvanceTransport = transport
        queue = queue.step(1, available) // Consume the final occurrence and unavailable tail once.
        shuffleSuspended = false
        shuffleBoundary = true
        releaseEngine()
        schedule()
    }

    private fun selectionPosition(id: String?): Float =
        podcastHistory?.get(id)?.resumePosition ?: 0f

    private fun cancelStartupAutoplay() {
        startupCancelled = true
        startupOccurrence = null
        autoplayAttempt = false
    }

    suspend fun startupAutoplay(enabled: Boolean) {
        if (autoplayPolicyEvaluated) return
        autoplayPolicyEvaluated = true
        restorationReady.await()
        if (enabled && startupEligible) {
            // Wait for the startup pass to validate cached availability. This is a single attempt.
            combine(library.completedScan, library.state) { scan, snapshot ->
                scan != null || (snapshot.ready && snapshot.summary.incomplete && !snapshot.summary.running)
            }.first { it }
        }
        val eligible = enabled && startupEligible
        startupOccurrence = null
        if (eligible && queue.current?.trackId?.let(available) == true) {
            autoplayAttempt = true
            startPlayback()
        }
        checkpoint()
    }

    fun markPodcast(id: String, finished: Boolean) {
        val history = podcastHistory ?: return
        if (queue.current?.trackId == id) {
            if (seekAfterFinish) {
                seekAfterFinish = false
                checkpoint()
            }
            if (!finished) {
                pause()
                position = 0f
            }
        }
        history.update(id) {
            it.copy(status = if (finished) PodcastStatus.Finished else PodcastStatus.Unplayed,
                position = if (finished) positionForFinished(id) else 0f)
        }
    }

    private fun positionForFinished(id: String) =
        library.state.value.tracksById[id]?.durationSeconds?.toFloat() ?: 0f

    fun play() {
        cancelStartupAutoplay()
        startPlayback()
    }

    private fun startPlayback() {
        cancelPendingPlaybackRequest()
        if (!loaded) { playAfterLoad = true; return }
        if (queue.current == null) { notice = if (podcasts) "Select an episode to start playback." else "Select a track to start playback."; return }
        if (!available(queue.current!!.trackId)) { notice = "Track unavailable"; return }
        failed.clear()
        allowPausedAdvance = false
        shuffleSuspended = false
        if (shuffleBoundary || remainderAdvancePending) {
            invalidateShuffle()
            playing = true
            schedule()
            return
        }
        if (queue.resumeAfterStop && orderingRequested) {
            playing = true
            remainderAdvancePending = true
            remainderAdvanceAutomatic = false
            remainderAdvanceTransport = false
            schedule()
            return
        }
        if (queue.resumeAfterStop) {
            val next = queue.step(1, available)
            if (next.currentId == queue.currentId) {
                if (repeatState.value != 2) return
                if (shuffleState.value) { playing = true; waitForShufflePass(); return }
                val first = queue.entries.firstOrNull { available(it.trackId) } ?: return
                queue = queue.copy(currentId = first.id, resumeAfterStop = false, scheduledIds = emptyList(),
                    consumedIds = emptySet(), replayIds = emptySet())
            } else queue = next
            position = selectionPosition(queue.current?.trackId)
        } else if (ended) { position = 0f; ended = false; releaseEngine() }
        else if (!seekAfterFinish && podcastHistory?.get(queue.current?.trackId)?.status == PodcastStatus.Finished) {
            position = 0f
        }
        else if (durationMs() > 0 && position * 1000 >= durationMs()) { playing = true; complete(); return }
        playing = true
        schedule()
    }
    fun pause() {
        cancelStartupAutoplay()
        cancelPendingPlaybackRequest()
        playAfterLoad = false
        allowPausedAdvance = false
        shuffleSuspended = true
        invalidateShuffle()
        playing = false
        savePodcastPosition()
        checkpoint()
        host?.publish()
    }
    fun selectOccurrence(id: String) {
        cancelPendingPlaybackRequest()
        val occurrence = queue.entries.firstOrNull { it.id == id } ?: return
        if (!available(occurrence.trackId)) { notice = "Track unavailable"; return }
        orderingRequested = false
        invalidateShuffle()
        artworkSelection = ArtworkSelectionTiming(artworkSelection.revision + 1)
        if (id == queue.currentId) { play(); return }
        queue = queue.select(id).copy(stopAfterId = null)
        position = selectionPosition(occurrence.trackId)
        playing = true
    }
    fun step(direction: Int) {
        if (!podcasts) advance(direction, transport = true)
        else if (queue.current?.trackId?.let(available) == true) {
            val limit = durationMs() / 1000f
            positionState.value = (position + if (direction < 0) -10f else 30f)
                .coerceIn(0f, if (limit > 0f) limit else Float.MAX_VALUE)
        }
    }

    private fun advance(direction: Int, transport: Boolean) {
        cancelPendingPlaybackRequest(cancelSelection = transport)
        if (queue.current == null) return
        if (direction < 0) { orderingRequested = false; remainderAdvancePending = false; invalidateShuffle() }
        if (direction > 0 && orderingRequested) {
            if (queue.stopAfterId == queue.currentId) queue = queue.copy(stopAfterId = null)
            remainderAdvancePending = true
            remainderAdvanceAutomatic = !transport
            remainderAdvanceTransport = transport
            shuffleSuspended = false
            allowPausedAdvance = !playing
            releaseEngine()
            schedule()
            return
        }
        if (direction < 0 && position > 3f) {
            position = 0f; releaseEngine(); schedule(); return
        }
        val old = queue
        var next = old.step(direction, available)
        if (direction > 0 && old.stopAfterId == old.currentId) next = next.copy(stopAfterId = null)
        if (next.currentId == old.currentId) {
            if (repeatState.value == 2) {
                if (direction > 0 && shuffleState.value) { queue = next; allowPausedAdvance = !playing; waitForShufflePass(transport); return }
                val entry = if (direction > 0) next.entries.firstOrNull { available(it.trackId) }
                    else next.entries.lastOrNull { available(it.trackId) }
                if (entry != null) next = next.copy(currentId = entry.id, resumeAfterStop = false, scheduledIds = emptyList(),
                    consumedIds = if (direction > 0) emptySet() else next.consumedIds,
                    replayIds = if (direction > 0) emptySet() else next.replayIds)
            } else if (direction > 0) {
                queue = next
                positionStateInternal(durationMs() / 1000f)
                ended = true; playing = false; releaseEngine(); checkpoint(); return
            }
        }
        selectQueue(next, transport)
        position = 0f
        releaseEngine()
        schedule()
    }
    private fun durationMs(): Int = if (prepared) runCatching { player?.duration ?: 0 }.getOrDefault(0)
        else (library.state.value.tracksById[queue.current?.trackId]?.durationSeconds ?: 0) * 1000
    private fun reconcileEngine() {
        if (shuffleBoundary || remainderAdvancePending) return
        if (queue.currentId != engineOccurrence) releaseEngine()
        if (queue.current == null) { if (playing) playing = false; releaseEngine(); return }
        if (playing && !available(queue.current!!.trackId)) {
            notice = "Track unavailable"; playing = false; return
        }
        if (playing && host == null) {
            try {
                val intent = Intent(app, PlaybackService::class.java)
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent) else app.startService(intent)
            } catch (_: RuntimeException) { notice = "Playback could not start. Open the app and press Play again."; playing = false }
            return
        }
        if (!playing) {
            if (prepared && pendingSeek) {
                pendingSeek = false
                player?.let { seekEngine(it, (position * 1000).toInt().coerceIn(0, durationMs().coerceAtLeast(0))) }
            }
            pauseEngine(); return
        }
        host?.publish()
        if (!focus && !requestFocus()) { notice = "Audio is busy. Press Play after the interruption."; pause(); return }
        if (player == null) prepare()
        else if (prepared) {
            val engine = player ?: return
            if (pendingSeek) {
                pendingSeek = false
                val target = (position * 1000).toInt().coerceIn(0, durationMs().coerceAtLeast(0))
                if (target >= durationMs() && durationMs() > 0) { complete(); return }
                seekEngine(engine, target)
            }
            if (!engine.isPlaying) startEngine(engine)
        }
    }
    private fun prepare() {
        val record = library.state.value.byId[queue.current?.trackId] ?: return
        val engine = MediaPlayer()
        player = engine; engineOccurrence = queue.currentId; prepared = false; newStart = true
        engine.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(if (podcasts) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC).build())
        engine.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
        engine.setOnPreparedListener {
            if (player === it) {
                prepared = true
                if (position > 0f) seekEngine(it, (position * 1000).toInt().coerceIn(0, it.duration.coerceAtLeast(0)))
                pendingSeek = false
                if (playing && focus) startEngine(it)
                host?.publish()
            }
        }
        engine.setOnSeekCompleteListener { if (player === it) seeking = false }
        engine.setOnCompletionListener { if (player === it && playing) complete() }
        engine.setOnErrorListener { source, _, _ -> if (player === source) recover(); true }
        // Providers may block when opening a descriptor; keep that work off the main thread.
        scope.launch {
            val descriptor = withContext(Dispatchers.IO) { runCatching { openAudio(Uri.parse(record.uri)) } }
            val asset = descriptor.getOrNull()
            if (player !== engine) { asset?.close(); return@launch }
            try {
                checkNotNull(asset)
                asset.use {
                    if (it.declaredLength < 0) engine.setDataSource(it.fileDescriptor)
                    else engine.setDataSource(it.fileDescriptor, it.startOffset, it.declaredLength)
                }
                engine.prepareAsync()
            } catch (_: Exception) { recover() }
        }
    }
    private fun seekEngine(engine: MediaPlayer, millis: Int) { seeking = true; engine.seekTo(millis) }
    private fun startEngine(engine: MediaPlayer) {
        try {
            engine.setVolume(if (ducked) .2f else 1f, if (ducked) .2f else 1f)
            engine.start()
            audiblePlayback = true
            seekAfterFinish = false
            val resumingStartup = autoplayAttempt
            autoplayAttempt = false
            val audible = queue.current?.trackId
            if (lastAudible != audible) { lastAudible = audible; if (!orderingRequested) invalidateShuffle(); schedule() }
            podcastHistory?.update(audible) { it.copy(status = PodcastStatus.InProgress, position = position) }
            if (newStart) {
                newStart = false
                val track = library.state.value.tracksById[queue.current?.trackId]
                checkpoint()
                if (track != null && !resumingStartup) scope.launch {
                    runCatching { library.editPlaylists { it.playbackStarted(track, System.currentTimeMillis()) } }
                        .onFailure { warning = "Recently played could not be saved." }
                }
            }
        } catch (_: RuntimeException) { recover() }
    }
    private fun complete() {
        seekAfterFinish = false
        allowPausedAdvance = false
        if (prepared) positionStateInternal(durationMs() / 1000f)
        podcastHistory?.update(queue.current?.trackId) { it.copy(status = PodcastStatus.Finished, position = position) }
        if (orderingRequested && queue.currentId != queue.stopAfterId &&
            (repeatState.value != 1 || queue.scheduledIds.isNotEmpty())) {
            remainderAdvancePending = true
            remainderAdvanceAutomatic = true
            remainderAdvanceTransport = false
            releaseEngine()
            schedule()
            return
        }
        if (shuffleState.value && repeatState.value == 2 && queue.currentId != queue.stopAfterId &&
            queue.entries.drop(queue.currentIndex + 1).none { available(it.trackId) }) {
            waitForShufflePass()
            return
        }
        val result = queue.complete(repeatState.value, available)
        queue = result.queue
        releaseEngine()
        if (result.playing) { position = selectionPosition(queue.current?.trackId); playing = true; schedule() }
        else { ended = !queue.resumeAfterStop; playing = false; checkpoint() }
    }
    private fun recover() {
        if (!playing) { releaseEngine(); return }
        if (autoplayAttempt) {
            pause()
            releaseEngine()
            notice = if (podcasts) "Episode unavailable" else "Track unavailable"
            return
        }
        val rejected = queue.currentId
        val attempted = failed + listOfNotNull(rejected)
        releaseEngine()
        notice = "Track could not play. Trying the next available track."
        val next = queue.entries.drop(queue.currentIndex + 1).firstOrNull { it.id !in attempted && available(it.trackId) }
        if (next == null) { queue = queue.step(1) { false }; playing = false; notice = "No remaining track could play." }
        else {
            queue = queue.select(next.id).copy(stopAfterId = queue.stopAfterId?.takeUnless { it == rejected }, scheduledIds = queue.scheduledIds - attempted)
            failed.addAll(attempted); position = selectionPosition(next.trackId); schedule()
        }
    }
    private fun pauseEngine() {
        if (prepared) runCatching {
            if (!pendingSeek && player?.isPlaying == true) positionStateInternal(player!!.currentPosition / 1000f)
            player?.pause()
        }
        abandonFocus()
        host?.publish()
    }
    private fun releaseEngine() {
        player?.release(); player = null; prepared = false; seeking = false; engineOccurrence = null
    }
    @Suppress("DEPRECATION")
    private fun requestFocus(): Boolean {
        val generation = ++focusGeneration
        val listener = AudioManager.OnAudioFocusChangeListener { event -> handler.post {
            if (generation == focusGeneration) when (event) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { ducked = true; player?.setVolume(.2f, .2f) }
                AudioManager.AUDIOFOCUS_GAIN -> { ducked = false; player?.setVolume(1f, 1f) }
                else -> pause()
            }
        } }
        focusListener = listener
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true).setAcceptsDelayedFocusGain(false).setOnAudioFocusChangeListener(listener, handler).build()
            focusRequest = request; audio.requestAudioFocus(request)
        } else audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        focus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!focus) abandonFocus()
        return focus
    }
    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        focusGeneration++
        if (Build.VERSION.SDK_INT >= 26) focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        else focusListener?.let { audio.abandonAudioFocus(it) }
        ducked = false
        focus = false; focusRequest = null; focusListener = null
        if (prepared) player?.setVolume(1f, 1f)
    }
    /** Invalidates queued/retrying saves before the reset journal is cleared. */
    suspend fun resetDurably() {
        val empty = withContext(Dispatchers.Main.immediate) {
            pause()
            writeGeneration.incrementAndGet()
            settingCollection = true
            bindCollection(ShuffleCollection(), emptyList())
            remainderAdvancePending = false
            queue = TrackQueue(); position = 0f; ended = false
            lastAudible = null
            pendingHistories.clear()
            settingCollection = false
            releaseEngine()
            PlaybackCheckpoint(DemoSession(queue, position, shuffleState.value, repeatState.value))
        }
        withContext(Dispatchers.IO) { writeMutex.withLock { store.save(empty); store.clearHistory(); store.save(empty) } }
    }
    fun hostReady(service: PlaybackHost) { host = service; schedule() }
    fun leaveMode() {
        pause()
        releaseEngine()
        host = null
    }
    fun currentTrack(): TrackMenuEntry? = library.state.value.tracksById[queue.current?.trackId]
    internal val isClosed get() = scope.coroutineContext[Job]?.isCancelled == true
    internal suspend fun awaitClosed() { scope.coroutineContext[Job]?.join() }
    internal fun close() { pause(); releaseEngine(); scope.cancel(); handler.removeCallbacks(reconcile) }
    fun hostDestroyed() { cancelCollectionSelection(); host = null; playing = false; releaseEngine(); checkpoint() }
}
