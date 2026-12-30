package com.example.clocarmus.library

import android.content.*
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import com.example.clocarmus.ui.player.*
import com.example.clocarmus.ui.startup.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal const val METADATA_READER_VERSION = 3
private const val SCAN_READ_PARALLELISM = 4
private const val SCAN_BATCH_SIZE = 32
private const val SCAN_PUBLISH_INTERVAL_MS = 250L

/** Process-owned, single scanner. All database/provider work runs on IO.
 * Requests arriving during traversal remain queued for a follow-up pass.
 */
internal class LocalLibrary(
    private val context: Context, private val documents: DocumentAccess = AndroidDocumentAccess(context),
    private val playlistFiles: PortablePlaylistAccess = PortablePlaylistFiles(context),
    private val podcasts: Boolean = false,
    private val podcastLocations: (String) -> Set<String> = { emptySet() },
    private val beforeStartup: suspend () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = LibraryDatabase(context, if (podcasts) "podcast-library.db" else "local-library.db")
    // Take fileMutex before mutex when both are needed. A file edit serializes
    // with changes to its track inputs, but never holds mutex across provider I/O.
    private val fileMutex = Mutex()
    @Volatile private var writingUri: Uri? = null
    private var playlistResolver: PlaylistResolver? = null
    @Volatile private var resolvedWith: PlaylistResolver? = null
    private val editedDuringScan = mutableSetOf<String>()
    private val verifiedFiles = mutableMapOf<String, PlaylistFile>()
    private val mutex = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val requestLock = Any()
    private val dirtySources = mutableSetOf<String>()
    private var allRequested = false
    private val dirtyTriggers = linkedSetOf<ScanTrigger>()
    private var scanJob: Job? = null
    private var nextPassId = 0L
    private var onboardingPassId: Long? = null
    private var generation = 0L
    private var directoryCache = emptyList<LibraryDirectory>()
    private var configuration = OnboardingState()
    private var folderFilter = FolderFilter()
    private val mutable = MutableStateFlow(LibrarySnapshot())
    val state = mutable.asStateFlow()
    private val diagnosticStore = ScanDiagnosticStore(context.getSharedPreferences(if (podcasts) "podcast-library-scan-diagnostics" else "library-scan-diagnostics", 0))
    private val mutableDiagnostics = MutableStateFlow(ScanDiagnosticHistory())
    val diagnostics = mutableDiagnostics.asStateFlow()
    // Retain the first terminal snapshot per configuration, even if later refreshes finish
    // before the startup consumer runs. Cached readiness and incremental records are not completion.
    internal data class CompletedScan(val configuration: OnboardingState, val records: List<LibraryRecord>)
    private val mutableCompletedScan = MutableStateFlow<CompletedScan?>(null)
    val completedScan = mutableCompletedScan.asStateFlow()
    private val mutableSourceConfiguration = MutableStateFlow<OnboardingState?>(null)
    val sourceConfiguration = mutableSourceConfiguration.asStateFlow()
    private val observers = mutableListOf<ContentObserver>()
    private val metadataPrefs = context.getSharedPreferences(if (podcasts) "podcast-library-metadata" else "library-metadata", 0)
    private val metadataRefreshIds = mutableSetOf<String>()
    private val podcastPrefs = context.getSharedPreferences(PODCAST_DIRECTORY_PREFS, 0)
    private val prefs = if (podcasts) podcastPrefs else context.getSharedPreferences("onboarding", 0)
    private fun podcastSubtree(): PodcastSubtree {
        val source = if (podcasts) null else loadOnboarding(podcastPrefs).folders.singleOrNull()?.uri
        return PodcastSubtree(source, source?.let(podcastLocations).orEmpty())
    }

    // Also include directories so music grants rooted inside opaque provider trees are recognized.
    @Volatile private var podcastCoverage: Pair<String, Set<String>>? = null
    // Captured under mutex before the first publish. Duplicate coverage notifications
    // must not cancel an in-flight music scan or invalidate its playlist resolver.
    private var activeSubtree = PodcastSubtree(null, emptySet())

    fun podcastLocations(source: String): Set<String> =
        podcastCoverage?.takeIf { it.first == source }?.second.orEmpty()

    private val podcastPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "folders") refreshPodcastSeparation()
    }

    fun refreshPodcastSeparation(): Job = scope.launch {
        mutex.withLock {
            val current = mutable.value
            if (!current.ready) return@launch // Startup reads the latest coverage under this lock.
            val next = podcastSubtree()
            if (next == activeSubtree) return@launch
            activeSubtree = next
            generation++
            scanJob?.cancel()
            playlistResolver = null
            resolvedWith = null
            publish(current.records, current.playlists, current.version)
        }
        refresh(trigger = ScanTrigger.CONFIGURATION)
    }

    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in setOf("folders", "exclusions", "resetPending")) scope.launch {
            mutex.withLock {
                val next = loadOnboarding(prefs)
                mutableSourceConfiguration.value = next
                if (configuration.folders != next.folders || configuration.exclusions != next.exclusions || next.resetPending) {
                    mutableCompletedScan.value = null
                    generation++
                    scanJob?.cancel()
                }
            }
            refresh(trigger = ScanTrigger.CONFIGURATION)
        }
    }

    private val storageReceiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, intent: Intent?) { refresh(trigger = ScanTrigger.STORAGE) } }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        if (!podcasts) podcastPrefs.registerOnSharedPreferenceChangeListener(podcastPreferenceListener)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT); addAction(Intent.ACTION_MEDIA_REMOVED); addDataScheme("file")
        }
        context.registerReceiver(storageReceiver, filter)
        scope.launch {
            try {
                beforeStartup()
                mutex.withLock {
                    activeSubtree = podcastSubtree()
                    mutableDiagnostics.value = diagnosticStore.load()
                    configuration = loadOnboarding(prefs)
                    folderFilter = readFolderFilter(configuration)
                    mutableSourceConfiguration.value = configuration
                    directoryCache = db.directories()
                    val records = db.records()
                    if (metadataPrefs.getInt("readerVersion", 0) < METADATA_READER_VERSION) {
                        metadataRefreshIds.addAll(records.map { it.id })
                        if (metadataRefreshIds.isEmpty()) metadataPrefs.edit().putInt("readerVersion", METADATA_READER_VERSION).commit()
                    }
                    val playlists = db.playlists() ?: if (podcasts) PlaylistLibrary() else loadPlaylists(context.getSharedPreferences("demo-playlists", 0))
                        .withoutMusic() // Preserve custom names; demo IDs never become real identities.
                    // Playback can restore from tracks while the smaller membership
                    // indexes load. Edits and reset still wait for this entire lock.
                    publish(records, playlists, db.version(), ready = true)
                    val portable = db.portablePlaylists()
                    if (portable.isNotEmpty() && !podcasts) publish(records, playlists, db.version(), portable = portable)
                }
                refresh(trigger = ScanTrigger.STARTUP)
                for (signal in requests) {
                    val wanted = synchronized(requestLock) {
                        val next = if (allRequested) emptySet() else dirtySources.toSet()
                        val triggers = dirtyTriggers.toSet()
                        dirtyTriggers.clear()
                        dirtySources.clear(); allRequested = false
                        next to triggers
                    }
                    scanJob = launch { scan(wanted.first, wanted.second) }
                    scanJob?.join()
                }
            } catch (exception: Exception) {
                mutable.value = mutable.value.copy(summary = ScanSummary(failures = listOf(exception.message ?: "Library could not open"), incomplete = true), ready = true)
            }
        }
    }
    fun refresh(source: String? = null, trigger: ScanTrigger = ScanTrigger.MANUAL) {
        synchronized(requestLock) {
            dirtyTriggers.add(trigger)
            if (source == null) allRequested = true else dirtySources.add(source)
            requests.trySend(Unit)
        }
    }
    /** Retained across Activity recreation; retries use the same serialized scanner. */
    fun onboardingScan(retry: Boolean = false): Long = synchronized(requestLock) {
        if (!retry) onboardingPassId?.let { return@synchronized it }
        val summary = state.value.summary
        val config = loadOnboarding(prefs)
        val matches = configuration.folders == config.folders && configuration.exclusions == config.exclusions
        val pass = if (!retry && summary.running && matches) summary.passId else {
            refresh(trigger = if (retry) ScanTrigger.ONBOARDING_RETRY else ScanTrigger.ONBOARDING)
            nextPassId + 1
        }
        onboardingPassId = pass
        pass
    }

    fun cancel() {
        synchronized(requestLock) {
            dirtySources.clear(); allRequested = false
            dirtyTriggers.clear()
            requests.tryReceive()
            scanJob?.cancel()
        }
    }
    private suspend inline fun <T> changeLibrary(block: () -> T): T =
        fileMutex.withLock { mutex.withLock { block() } }

    suspend fun close() = withContext(Dispatchers.IO) {
        // Let the scanner flush completed work before closing its database.
        scope.coroutineContext[Job]?.cancelAndJoin()
        changeLibrary {
            prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            if (!podcasts) podcastPrefs.unregisterOnSharedPreferenceChangeListener(podcastPreferenceListener)
            context.unregisterReceiver(storageReceiver)
            observers.forEach { runCatching { context.contentResolver.unregisterContentObserver(it) } }
            db.close()
        }
    }

    suspend fun editPlaylists(edit: (PlaylistLibrary) -> PlaylistLibrary) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val snapshot = mutable.value
            val playlists = edit(snapshot.playlists).retaining(snapshot.byId.keys)
            val version = db.commit(emptyList(), emptyList(), playlists)
            mutable.value = snapshot.copy(playlists = playlists, version = version)
        }
    }

    private suspend fun cachedDocument(playlist: IndexedPlaylist): PlaylistDocument {
        val bytes = mutex.withLock { db.playlistBytes(playlist) }
        return PlaylistDocument.parse(bytes, playlist.filename)
    }

    suspend fun playlistPaths(playlist: IndexedPlaylist): List<String>? = withContext(Dispatchers.IO) {
        try {
            val bytes = mutex.withLock {
                if (mutable.value.portablePlaylists.none { it.id == playlist.id && it.revision == playlist.revision }) {
                    return@withContext null
                }
                db.playlistBytes(playlist)
            }
            PlaylistDocument.parse(bytes, playlist.filename).paths
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            android.util.Log.w("ClocarmusScan", "Could not read cached playlist paths", exception)
            null
        }
    }

    suspend fun exportPlaylist(id: String, destination: Uri) = withContext(Dispatchers.IO) {
        state.first { it.ready }
        fileMutex.withLock {
            val snapshot = mutex.withLock { mutable.value }
            val portable = snapshot.portablePlaylists.firstOrNull { it.id == id }
            val custom = snapshot.playlists.custom.firstOrNull { it.id == id }
            check(portable != null || custom != null || id == FAVORITES) { "This playlist is no longer available." }
            check(portable?.canExport != false) { "The playlist must be read before it can be exported." }
            val documentId = destination.playlistDocumentId()
            val location = documentId?.let { documentLocation(destination, it) }
            check(location == null || snapshot.portablePlaylists.none { it.location == location }) {
                "Choose a new playlist file."
            }
            val roots = loadOnboarding(prefs).folders.associate { it.uri to playlistRoot(it.uri) }
            val target = playlistDestination(context.contentResolver, destination, documentId)
            val entries = if (portable == null) {
                snapshot.playlists.trackIds(id).asSequence().map { trackId ->
                    exportTrackReference(target, snapshot.byId[trackId], roots)
                }
            } else {
                val root = playlistRoot(portable.source)
                cachedDocument(portable).paths.asSequence().mapIndexed { index, path ->
                    val track = portable.trackIds.getOrNull(index)?.let(snapshot.byId::get)
                    exportTrackReference(target, track, roots, root, portable.directory.names, path)
                }
            }
            val output = java.io.ByteArrayOutputStream()
            output.bufferedWriter(Charsets.UTF_8).use { writer ->
                entries.forEach { writer.append(it).append('\n') }
            }
            val bytes = output.toByteArray()
            playlistFiles.export(destination, bytes)
        }
    }

    private fun resolverFor(records: List<LibraryRecord>, sources: Set<String>): PlaylistResolver {
        val cached = playlistResolver
        if (cached != null && cached.matches(records, sources)) return cached
        return PlaylistResolver(records, sources, activeSubtree).also { playlistResolver = it }
    }

    private class PreparedEdit(val bytes: ByteArray, val playlist: IndexedPlaylist)

    private fun preparePlaylistEdit(
        playlist: IndexedPlaylist, edit: PortablePlaylistEdit, original: ByteArray,
        addition: String?, resolver: PlaylistResolver
    ): PreparedEdit? {
        val current by lazy { PlaylistDocument.parse(original, playlist.filename) }
        val document = when (edit) {
            is PortablePlaylistEdit.Delete -> return null
            is PortablePlaylistEdit.Add -> current.append(checkNotNull(addition))
            is PortablePlaylistEdit.Remove -> current.remove(edit.index)
            is PortablePlaylistEdit.Move -> current.move(edit.from, edit.to)
            is PortablePlaylistEdit.Restore -> current
        }
        val restore = edit is PortablePlaylistEdit.Restore
        val bytes = if (restore) original else document.bytes()
        val revision = playlistRevision(bytes)
        // Removing or moving lines can change encoding detection for an unmarked file.
        // Resolve from the saved bytes if a legacy encoding or a newly exposed BOM can affect paths.
        val needsRedecode = !restore && document.bom.isEmpty() &&
            (document.encoding != "UTF-8" || bytes.hasUtf8PlaylistBom())
        val ids = if (needsRedecode) {
            resolver.membership(PlaylistDocument.parse(bytes, playlist.filename), playlist.directory)
        } else if (resolver === resolvedWith && (!restore || revision == playlist.revision)) {
            edit.editMembership(playlist.trackIds)
        } else {
            resolver.membership(document, playlist.directory)
        }
        return PreparedEdit(bytes, playlist.copy(revision = revision, trackIds = ids, interruptedWrite = false))
    }

    suspend fun editPortablePlaylist(edit: PortablePlaylistEdit) = withContext(Dispatchers.IO + NonCancellable) {
        fileMutex.withLock {
            val config = loadOnboarding(prefs)
            val snapshot = mutex.withLock {
                check(mutable.value.ready && !config.resetPending && config.folders == configuration.folders &&
                    config.exclusions == configuration.exclusions && config.folders.any { it.uri == edit.source }) {
                    "The library folders changed. Rescan and try again."
                }
                mutable.value
            }
            val playlist = snapshot.portablePlaylists.firstOrNull { it.id == edit.playlist.id }
            check(playlist != null && playlist.available && playlist.source == edit.source &&
                playlist.uri == edit.playlist.uri && playlist.revision == edit.playlist.revision) {
                "The playlist is unavailable or changed. Reopen it and try again."
            }
            check(playlistFiles.hasWriteGrant(edit.source)) { "Write access to this library folder is required." }
            val resolver = mutex.withLock {
                resolverFor(snapshot.records, config.folders.mapTo(hashSetOf()) { it.uri })
            }
            // Validation failures before provider access have no storage side effects.
            val addition = if (edit is PortablePlaylistEdit.Add) {
                checkNotNull(resolver.reference(playlist.directory, snapshot.byId[edit.trackId])) {
                    "Choose an accessible track on the same storage volume or in this library folder."
                }
            } else null
            val uri = Uri.parse(playlist.uri)
            val restore = edit is PortablePlaylistEdit.Restore
            check(restore || !playlist.interruptedWrite) { "Restore the interrupted save before editing this playlist." }
            var uncertain = true
            try {
                val disk = playlistFiles.read(uri)
                val original = if (restore) {
                    val journal = checkNotNull(mutex.withLock { db.playlistWrite(playlist.id) }) {
                        "There is no interrupted save to restore."
                    }
                    check(journal.isInterrupted(disk)) { "The playlist file changed. Rescan and check its contents." }
                    journal.original
                } else {
                    val cached = mutex.withLock { db.playlistBytes(playlist) }
                    check(disk.contentEquals(cached)) { "The playlist changed in storage. Rescan and try again." }
                    cached
                }
                uncertain = false
                val result = preparePlaylistEdit(playlist, edit, original, addition, resolver)
                val latest = loadOnboarding(prefs)
                check(!latest.resetPending && config.folders == latest.folders && config.exclusions == latest.exclusions) {
                    "The library folders changed. Rescan and try again."
                }
                uncertain = true
                writingUri = uri
                try {
                    if (result == null) {
                        playlistFiles.delete(uri)
                    } else {
                        playlistFiles.write(uri, disk, result.bytes) {
                            mutex.withLock { db.beginPlaylistWrite(playlist.id, original, disk, result.bytes) }
                        }
                    }
                } finally {
                    writingUri = null
                }
                if (result != null && result.playlist.revision != playlist.revision) {
                    mutex.withLock { db.stageDocument(playlist.id, result.playlist.revision, result.bytes) }
                }
                mutex.withLock {
                    val live = mutable.value
                    val updated = live.portablePlaylists.mapNotNull { if (it.id == playlist.id) result?.playlist else it }
                    val version = db.commit(emptyList(), emptyList(), live.playlists,
                        portableBefore = live.portablePlaylists, portableAfter = updated)
                    mutable.value = live.copy(portablePlaylists = updated, version = version)
                    invalidateScannedFile(playlist.id)
                    db.clearPlaylistWrite(playlist.id)
                }
            } catch (exception: Exception) {
                if (uncertain) {
                    mutex.withLock { invalidateScannedFile(playlist.id) }
                    refresh(edit.source)
                }
                throw exception
            }
        }
    }

    private fun invalidateScannedFile(id: String) {
        if (mutable.value.summary.running) editedDuringScan += id
        verifiedFiles.remove(id)
    }

    private suspend fun resolveCached(playlist: IndexedPlaylist, resolver: PlaylistResolver): IndexedPlaylist {
        return playlist.copy(trackIds = resolver.membership(cachedDocument(playlist), playlist.directory))
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        changeLibrary {
            generation++
            playlistResolver = null
            resolvedWith = null
            verifiedFiles.clear()
            scanJob?.cancel()
            val snapshot = mutable.value
            val playlists = (if (snapshot.ready) snapshot.playlists else db.playlists()
                ?: loadPlaylists(context.getSharedPreferences("demo-playlists", 0))).withoutMusic()
            directoryCache = emptyList()
            val portable = if (snapshot.ready) snapshot.portablePlaylists else db.portablePlaylists()
            val version = db.commit(emptyList(), db.records().map { it.id }, playlists, directoryCache,
                portableBefore = portable, portableAfter = emptyList())
            configuration = loadOnboarding(prefs)
            folderFilter = readFolderFilter(configuration)
            publish(emptyList(), playlists, version, portable = emptyList())
            mutable.value = mutable.value.copy(summary = ScanSummary())
            mutableDiagnostics.value = ScanDiagnosticHistory()
            if (!diagnosticStore.save(mutableDiagnostics.value)) android.util.Log.w("ClocarmusScan", "Could not clear retained diagnostics")
        }
    }
    suspend fun removeMissing(previewIds: Set<String>) = withContext(Dispatchers.IO) {
        changeLibrary {
            val snapshot = mutable.value
            val removed = snapshot.records.filter { it.id in previewIds && it.availability == Availability.MISSING && stillMissing(it) }.map { it.id }.toSet()
            val retained = snapshot.records.filterNot { it.id in removed }
            val playlists = snapshot.playlists.retaining(retained.map { it.id }.toSet())
            val version = db.commit(emptyList(), removed, playlists)
            publish(retained, playlists, version)
        }
    }
    /** Recheck provider evidence at confirmation time; permission failures are not absence. */
    private fun stillMissing(record: LibraryRecord): Boolean {
        if (mutable.value.summary.running) return false
        val config = loadOnboarding(prefs)
        return record.paths.isNotEmpty() && record.paths.all { path ->
            if (config.folders.none { it.uri == path.source } || path.directories.any { it in config.exclusions }) false
            else try {
                val tree = Uri.parse(path.source)
                var parent = DocumentsContract.getTreeDocumentId(tree)
                val ids = path.directories.map { DocumentsContract.getDocumentId(Uri.parse(it)) } + DocumentsContract.getDocumentId(Uri.parse(record.uri))
                var absent = false
                for (id in ids) {
                    var found = false
                    documents.children(tree, parent).use { cursor ->
                        if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) return false
                        while (cursor.moveToNext()) if (cursor.getString(0) == id) found = true
                    }
                    if (!found) { absent = true; break }
                    parent = id
                }
                absent
            } catch (_: Exception) { false }
        }
    }
    private fun readFolderFilter(config: OnboardingState): FolderFilter {
        val source = config.folders.firstOrNull()?.uri
        return FolderFilter.decode(prefs.getString(FolderFilter.PREFERENCE_KEY, null))
            ?.takeIf { source != null && it.source == source } ?: FolderFilter(source)
    }

    suspend fun applyFolderFilter(next: FolderFilter) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val previous = folderFilter
            synchronized(prefs) {
                val config = loadOnboarding(prefs)
                check(next.source != null && next.source == configuration.folders.firstOrNull()?.uri &&
                    next.source == config.folders.firstOrNull()?.uri && !config.resetPending) {
                    "The main music folder changed. Reopen Filter to edit its settings."
                }
                if (previous == next) return@withLock
                if (!prefs.edit().putString(FolderFilter.PREFERENCE_KEY, next.encode()).commit()) {
                    prefs.edit().putString(FolderFilter.PREFERENCE_KEY, previous.encode()).apply()
                    error("Could not save the folder filter. Please try again.")
                }
            }
            folderFilter = next
            val snapshot = mutable.value
            publish(snapshot.records, snapshot.playlists, snapshot.version)
        }
    }

    private fun publish(
        records: List<LibraryRecord>, playlists: PlaylistLibrary, version: Long, ready: Boolean = mutable.value.ready,
        portable: List<IndexedPlaylist> = mutable.value.portablePlaylists
    ) {
        if (records !== mutable.value.records) {
            playlistResolver = null
            resolvedWith = null
        }
        val subtree = activeSubtree
        val activePodcastSource = configuration.folders.singleOrNull()?.uri
        val visibleRecords = if (!podcasts) records else records.map { record ->
            if (record.paths.none { it.source == activePodcastSource } && record.availability == Availability.AVAILABLE)
                record.copy(availability = Availability.DISCONNECTED)
            else record
        }
        if (podcasts && activePodcastSource != null) {
            val locations = records.filter { it.paths.any { path -> path.source == activePodcastSource } }
                .mapTo(hashSetOf()) { it.location }
            directoryCache.filter { it.source == activePodcastSource }.forEach { directory ->
                val uri = Uri.parse(directory.id)
                runCatching {
                    val id = if (directory.parent == null) DocumentsContract.getTreeDocumentId(uri)
                        else DocumentsContract.getDocumentId(uri)
                    locations.add(documentLocation(uri, id))
                }
            }
            podcastCoverage = activePodcastSource to locations
        }
        val entries = linkedMapOf<String, FolderEntry>()
        val tracks = mutableListOf<FolderEntry>()
        val filteredOut = hashSetOf<String>()
        val podcastExcluded = hashSetOf<String>()
        directoryCache.filterNot { subtree.containsUri(it.id) }.forEach { entries[it.id] = FolderEntry(it.id, it.name, it.parent, available = it.available) }
        val coveredSources = hashSetOf<String>()
        val accessibleSources = hashSetOf<String>()
        records.forEach { record ->
            record.paths.forEach { path ->
                coveredSources += path.source
                if (record.availability == Availability.AVAILABLE) accessibleSources += path.source
            }
        }
        configuration.folders.forEach { source ->
            val accessible = entries[source.uri]?.available ?: (source.uri in accessibleSources || source.uri !in coveredSources)
            entries[source.uri] = FolderEntry(source.uri, source.name, available = accessible)
        }
        records.forEach { record ->
            if (subtree.contains(record)) {
                podcastExcluded.add(record.id)
                filteredOut.add(record.id)
                return@forEach
            }
            var included = false
            record.paths.forEachIndexed { index, path ->
                var parent = path.source
                path.directories.forEachIndexed { i, id ->
                    if (id !in entries) entries[id] = FolderEntry(id, path.names[i], parent, available = record.availability == Availability.AVAILABLE)
                    parent = id
                }
                if (folderFilter.includes(path)) {
                    included = true
                    // Overlapping sources share one track ID; folder rows use occurrence IDs.
                    tracks += FolderEntry("${record.id}:$index", record.filename, parent,
                        record.track.copy(id = record.id, available = record.availability == Availability.AVAILABLE),
                        available = record.availability == Availability.AVAILABLE)
                }
            }
            if (folderFilter.enabled && !included) filteredOut.add(record.id)
        }
        val paths = folderFilterPaths(entries.values)
        mutable.value = mutable.value.withTracks(visibleRecords, filteredOut).copy(
            playlists = playlists, version = version, ready = ready, podcastExcludedIds = podcastExcluded,
            portablePlaylists = portable.filterNot { subtree.containsUri(it.source) ||
                it.directory.directories.any(subtree::containsUri) },
            folders = filteredFolderTree(paths, tracks, folderFilter, configuration.exclusions),
            folderFilter = folderFilter, filterFolders = paths.filter { it.path.source == folderFilter.source }
        )
    }
    /** Pass-local observations are kept private until the generation-checked merge. */
    private inner class PlaylistScan(
        private val startedGeneration: Long,
        private val before: LibrarySnapshot,
        private val records: List<LibraryRecord>,
        private val sources: Set<String>,
        private val requested: Set<String>,
        private val completed: Set<String>,
        private val foreground: Boolean,
        documents: List<PlaylistFile>
    ) {
        private val failed = requested - completed
        private val previous = before.portablePlaylists.associateBy { it.id }
        private val observed = documents.groupBy { it.id }
        private val readFailures = hashSetOf<String>()
        private val scanned = linkedMapOf<String, IndexedPlaylist>()
        private val clearJournals = mutableSetOf<String>()
        private val verified = mutableMapOf<String, PlaylistFile>()
        private lateinit var resolver: PlaylistResolver
        private var sameTracks = false

        private suspend fun readPortableFile(file: PlaylistFile, previous: IndexedPlaylist?): IndexedPlaylist {
            val samePath = previous != null && previous.directory == file.directory && previous.filename == file.name
            if (foreground && sameTracks && samePath && previous.available &&
                !previous.interruptedWrite && verified[file.id] == file) return previous

            val actual = playlistFiles.read(file.uri)
            currentCoroutineContext().ensureActive()
            val journal = mutex.withLock { db.playlistWrite(file.id) }
            val interrupted = journal?.isInterrupted(actual) == true
            val bytes = if (interrupted) journal!!.original else actual
            val revision = playlistRevision(bytes)
            val ids = if (sameTracks && samePath && previous?.available == true && previous.revision == revision) {
                previous.trackIds
            } else {
                resolver.membership(PlaylistDocument.parse(bytes, file.name), file.directory)
            }
            if (previous?.revision != revision) {
                mutex.withLock {
                    currentCoroutineContext().ensureActive()
                    if (file.id !in editedDuringScan) db.stageDocument(file.id, revision, bytes)
                }
            }
            if (journal != null && !interrupted) clearJournals += file.id
            if (!interrupted && file.modified > 0 && file.size == actual.size.toLong()) verified[file.id] = file
            else verified.remove(file.id)
            val next = IndexedPlaylist(file.directory.source, file.uri.toString(), file.location, file.name,
                file.directory, revision, ids, interruptedWrite = interrupted, contentsRead = true)
            return previous?.takeIf { it == next } ?: next
        }

        suspend fun read(initial: ScanSummary): ScanSummary {
            mutex.withLock {
                if (generation != startedGeneration) throw CancellationException("Scan superseded")
                resolver = resolverFor(records, sources - failed)
                sameTracks = resolver === resolvedWith
                verified.putAll(verifiedFiles)
            }
            var summary = initial
            for ((id, files) in observed) {
                val accesses = files.filter { it.directory.source in completed }
                val first = accesses.firstOrNull() ?: continue
                val old = previous[id]
                var loaded: IndexedPlaylist? = null
                for (file in accesses.sortedBy { it.directory.source != old?.source }) {
                    currentCoroutineContext().ensureActive()
                    try {
                        loaded = readPortableFile(file, old)
                        break
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (exception: Exception) {
                        readFailures += file.directory.source
                        summary = summary.copy(incomplete = true,
                            failures = summary.failures + "${file.name}: ${exception.message ?: "Playlist unavailable"}")
                    }
                }
                scanned[id] = when {
                    loaded == null -> old?.copy(available = false) ?: run {
                        val bytes = byteArrayOf()
                        val revision = playlistRevision(bytes)
                        mutex.withLock {
                            currentCoroutineContext().ensureActive()
                            if (id !in editedDuringScan) db.stageDocument(id, revision, bytes)
                        }
                        IndexedPlaylist(first.directory.source, first.uri.toString(), first.location, first.name,
                            first.directory, revision, emptyList(), available = false, contentsRead = false)
                    }
                    old?.available == true && old.source !in requested ->
                        loaded.copy(source = old.source, uri = old.uri, directory = old.directory)
                    else -> loaded
                }
            }
            return summary
        }

        suspend fun commit(
            changed: List<LibraryRecord>, directoriesSeen: Set<String>,
            failedSources: Map<String, Availability>, timings: ScanTimings
        ) {
            // Only the final merge needs to exclude concurrent file edits. Never
            // replace a newer edit or resurrect a file deleted during traversal.
            fileMutex.withLock {
                val liveFiles = mutex.withLock {
                    currentCoroutineContext().ensureActive()
                    if (generation != startedGeneration) return
                    mutable.value.portablePlaylists
                }
                for (id in editedDuringScan) {
                    scanned.remove(id)
                    verified.remove(id)
                    clearJournals.remove(id)
                }
                for (old in liveFiles) {
                    currentCoroutineContext().ensureActive()
                    val edited = old.id in editedDuringScan
                    when {
                        old.id in scanned -> continue
                        old.source in failed || (!edited && old.id in observed) -> scanned[old.id] = old.copy(available = false)
                        !edited && old.source in completed && old.source !in readFailures -> continue
                        old.available && (!sameTracks || edited && !resolver.matches(before.records, sources)) ->
                            scanned[old.id] = resolveCached(old, resolver)
                        else -> scanned[old.id] = old
                    }
                }
                val portable = scanned.values.sortedBy { it.id }
                mutex.withLock {
                    currentCoroutineContext().ensureActive()
                    if (generation != startedGeneration) return
                    val live = mutable.value
                    val directories = directoryCache.filter { it.source !in completed || it.id in directoriesSeen }
                        .map { if (it.source in failedSources) it.copy(available = false) else it }
                    val version = timings.measure(ScanStage.COMMIT) {
                        db.commit(changed, emptyList(), live.playlists, directories, live.portablePlaylists, portable)
                    }
                    directoryCache = directories
                    if (version != live.version || podcasts) timings.measure(ScanStage.PUBLISH) {
                        publish(records, live.playlists, version, portable = portable)
                    }
                    resolvedWith = resolver
                    playlistResolver = resolver
                    verifiedFiles.clear()
                    verifiedFiles.putAll(verified.filterKeys { it in scanned })
                    clearJournals.forEach(db::clearPlaylistWrite)
                }
            }
        }
    }

    private suspend fun beginScan(
        config: OnboardingState, configChanged: Boolean, summary: ScanSummary, timings: ScanTimings
    ): Pair<Long, PodcastSubtree> = changeLibrary {
        configuration = config
        val previousFilter = folderFilter
        folderFilter = readFolderFilter(config)
        generation++
        editedDuringScan.clear()
        val before = mutable.value
        val retained = if (podcasts) before.records else before.records.mapNotNull { record ->
            val paths = record.paths.filter { path -> config.folders.any { it.uri == path.source } && path.directories.none { it in config.exclusions } }
            record.copy(paths = paths).takeIf { paths.isNotEmpty() }
        }
        val playlists = before.playlists.retaining(retained.map { it.id }.toSet())
        val removed = before.records.map { it.id }.toSet() - retained.map { it.id }.toSet()
        val sources = config.folders.mapTo(hashSetOf()) { it.uri }
        directoryCache = directoryCache.filter { it.source in sources }
        val changed = retained.filter { before.byId[it.id] != it }
        val retainedPortable = before.portablePlaylists.filter {
            it.source in sources && it.directory.directories.none(config.exclusions::contains)
        }
        val version = timings.measure(ScanStage.COMMIT) {
            db.commit(changed, removed, playlists, directoryCache, before.portablePlaylists, retainedPortable)
        }
        if (version != before.version || configChanged || folderFilter != previousFilter) timings.measure(ScanStage.PUBLISH) {
            val records = if (changed.isEmpty() && removed.isEmpty()) before.records else retained
            publish(records, playlists, version, portable = retainedPortable)
        }
        mutable.value = mutable.value.copy(summary = summary)
        generation to activeSubtree
    }

    private suspend fun scan(wanted: Set<String>, triggers: Set<ScanTrigger>) = coroutineScope { scanPass(wanted, triggers, this) }

    private suspend fun scanPass(wanted: Set<String>, triggers: Set<ScanTrigger>, readScope: CoroutineScope) {
        val timings = ScanTimings()
        val scanId = UUID.randomUUID().toString()
        val triggerNames = triggers.sortedBy { it.name }.joinToString(",") { it.name }
        val startedAt = System.currentTimeMillis()
        val recordsBefore = mutable.value.records.size
        var summary = ScanSummary(running = true, passId = synchronized(requestLock) { ++nextPassId })
        var cancelled = false
        val config = loadOnboarding(prefs)
        val configChanged = configuration.folders != config.folders || configuration.exclusions != config.exclusions
        if (config.resetPending) return
        val (startedGeneration, subtree) = beginScan(config, configChanged, summary, timings)
        context.contentResolver.let { resolver -> observers.forEach { runCatching { resolver.unregisterContentObserver(it) } }; observers.clear() }
        config.folders.forEach { source ->
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { refresh(source.uri, ScanTrigger.PROVIDER) }

                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    // The writer verifies this exact document after flushing. Broader
                    // notifications can include unrelated changes and must be scanned.
                    if (uri == null || uri != writingUri) onChange(selfChange)
                }
            }
            runCatching { context.contentResolver.registerContentObserver(Uri.parse(source.uri), true, observer); observers.add(observer) }
        }
        val initial = mutable.value
        val original = initial.records
        val originalsByLocation = original.associateBy { it.location }
        val originalsById = initial.byId
        val originalFingerprints = original.mapTo(hashSetOf()) { it.fingerprint }
        val recordsById = original.associateByTo(linkedMapOf()) { it.id }
        val recordsByLocation = original.associateByTo(hashMapOf()) { it.location }
        val directoriesById = directoryCache.associateByTo(linkedMapOf()) { it.id }
        val staged = linkedMapOf<String, LibraryRecord>()
        val refreshedMetadata = mutableSetOf<String>()
        var directoriesChanged = false
        var lastPublish = SystemClock.elapsedRealtime()
        var publishedTrack = false
        val pending = linkedMapOf<String, LibraryRecord>()
        val availableLocations = mutableSetOf<String>()
        val seen = mutableMapOf<String, MutableSet<String>>()
        val directoriesSeen = mutableSetOf<String>()
        val completed = mutableSetOf<String>()
        val failedSources = mutableMapOf<String, Availability>()
        val playlistDocuments = mutableListOf<PlaylistFile>()
        val requested = config.folders.filter { configChanged || wanted.isEmpty() || it.uri in wanted }
        suspend fun flush() {
            changeLibrary {
                if (generation != startedGeneration) return
                if (staged.isEmpty() && !directoriesChanged) return
                val before = mutable.value
                // Playlist edits may have arrived during provider work. Extend the current
                // memberships once per batch rather than sorting/serializing per file.
                val importedIds = before.playlists.imported.mapTo(hashSetOf()) { it.id }
                val added = staged.values.filter { it.id !in importedIds }.map { TimedTrack(it.id, it.importedAt) }
                val playlists = if (added.isEmpty()) before.playlists else before.playlists.copy(
                    imported = (before.playlists.imported + added).sortedByDescending { it.timestamp })
                val directories = if (directoriesChanged) directoriesById.values.toList() else null
                val version = timings.measure(ScanStage.COMMIT) { db.commit(staged.values, emptyList(), playlists, directories) }
                if (directories != null) directoryCache = directories
                metadataRefreshIds.removeAll(refreshedMetadata)
                refreshedMetadata.clear()
                if (version != before.version) timings.measure(ScanStage.PUBLISH) {
                    val records = if (staged.isEmpty()) before.records else recordsById.values.toList()
                    publish(records, playlists, version)
                }
                staged.clear()
                directoriesChanged = false
                mutable.value = mutable.value.copy(summary = summary.copy(elapsedMillis = timings.elapsedMillis))
                lastPublish = SystemClock.elapsedRealtime()
            }
        }
        suspend fun flushIfDue() {
            if (staged.size >= SCAN_BATCH_SIZE || SystemClock.elapsedRealtime() - lastPublish >= SCAN_PUBLISH_INTERVAL_MS) flush()
        }
        suspend fun save(record: LibraryRecord) {
            currentCoroutineContext().ensureActive()
            val previous = recordsById[record.id]
            val paths = previous?.paths.orEmpty().groupBy { it.source }.toMutableMap()
            paths.putAll(record.paths.groupBy { it.source })
            // Keep the first usable access handle in this pass. Overlapping grants
            // must not alternate URI payloads (and rewrite every track) on each visit.
            val uri = if (previous?.location == record.location && record.location in availableLocations) previous.uri else record.uri
            val merged = record.copy(uri = uri, paths = paths.values.flatten().distinct())
            if (record.availability == Availability.AVAILABLE) availableLocations.add(record.location)
            if (merged == previous) return
            summary = when {
                previous == null -> summary.copy(added = summary.added + 1)
                previous.track != record.track || previous.fingerprint != record.fingerprint || previous.location != record.location -> summary.copy(updated = summary.updated + 1)
                else -> summary
            }
            if (previous != null) recordsByLocation.remove(previous.location)
            recordsById[merged.id] = merged
            recordsByLocation[merged.location] = merged
            staged[merged.id] = merged
            if (!publishedTrack) { flush(); publishedTrack = true } else flushIfDue()
        }
        val inFlight = mutableSetOf<String>()
        val reads = ScanReadQueue<ScanAudioRead>(readScope, SCAN_READ_PARALLELISM) { result ->
            inFlight.remove(result.document.location)
            val (document, path, known, trackId, outcome) = result
            val failure = outcome.exceptionOrNull()
            if (failure != null) {
                summary = summary.copy(failures = summary.failures + "${document.name}: ${failure.message ?: "Unreadable audio"}")
                if (known != null) save(known.copy(paths = listOf(path), availability = Availability.UNREADABLE))
            } else {
                val (metadata, fingerprint) = outcome.getOrThrow()
                val record = LibraryRecord(trackId, document.location, document.uri.toString(), document.name,
                    document.size, document.modified, fingerprint, metadata,
                    known?.importedAt ?: result.importedAt, listOf(path)).let { if (podcasts) it.podcastMetadata() else it }
                if (known == null && fingerprint.isNotEmpty() && fingerprint in originalFingerprints) {
                    pending[document.location] = record
                } else {
                    refreshedMetadata.add(trackId)
                    save(record)
                    if (trackId !in staged) metadataRefreshIds.remove(trackId)
                }
            }
        }
        try {
            for (source in requested) {
                val tree = Uri.parse(source.uri)
                val sourceSeen = seen.getOrPut(source.uri) { mutableSetOf() }
                var complete = true
                val visited = mutableSetOf<String>()
                suspend fun walk(id: String, directories: List<String>, names: List<String>, includeAudio: Boolean) {
                    currentCoroutineContext().ensureActive()
                    flushIfDue()
                    if (!visited.add(id)) { complete = false; return }
                    val cursor = timings.measure(ScanStage.QUERY) { documents.children(tree, id) }
                    val directoryId = directories.lastOrNull() ?: source.uri
                    directoriesSeen.add(directoryId)
                    cursor.use {
                        val directory = LibraryDirectory(source.uri, directoryId, names.lastOrNull() ?: source.name,
                            if (directories.isEmpty()) null else directories.dropLast(1).lastOrNull() ?: source.uri)
                        if (directoriesById.put(directoryId, directory) != directory) directoriesChanged = true
                        while (it.moveToNext()) {
                            currentCoroutineContext().ensureActive()
                            flushIfDue()
                            val docId = it.getString(0)
                            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                            val name = it.getString(1) ?: docId
                            val mime = it.getString(2) ?: ""
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val child = uri.toString()
                                if (subtree.contains(tree.authority, docId)) continue
                                val includeChildAudio = includeAudio && child !in config.exclusions
                                if (includeChildAudio || !includeAudio) {
                                    walk(docId, directories + child, names + name, includeChildAudio)
                                } else if (source == config.folders.firstOrNull()) {
                                    try {
                                        walk(docId, directories + child, names + name, false)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (exception: Exception) {
                                        // This branch is traversed for the editor only.
                                        complete = false
                                        summary = summary.copy(failures = summary.failures + "$name: ${exception.message ?: "Folder unavailable"}")
                                    }
                                }
                            } else if (subtree.contains(tree.authority, docId)) {
                                continue
                            } else if (includeAudio && isPlaylistFile(name)) {
                                if (podcasts) continue
                                val file = PlaylistFile(uri, documentLocation(tree, docId), name,
                                    LibraryPath(source.uri, directories, names),
                                    if (it.isNull(3)) -1 else it.getLong(3), if (it.isNull(4)) 0 else it.getLong(4))
                                playlistDocuments += file
                            } else if (includeAudio && (audioCandidate(name, mime) || documentLocation(tree, docId) in originalsByLocation)) {
                                val location = documentLocation(tree, docId)
                                sourceSeen.add(location)
                                val path = LibraryPath(source.uri, directories, names)
                                // A repeated physical location (overlapping grants) must
                                // see the first read before deciding whether to read again.
                                if (location in inFlight) reads.drain()
                                val known = recordsByLocation[location]
                                val document = AudioDocument(uri, location, name, mime, if (it.isNull(3)) -1 else it.getLong(3), if (it.isNull(4)) 0 else it.getLong(4))
                                if (document.size < 0 || document.modified <= 0) timings.unreliableAttributes.incrementAndGet()
                                if (known != null && (known.id !in metadataRefreshIds || known.id in refreshedMetadata) && document.size >= 0 && document.modified > 0 && known.size == document.size && known.modified == document.modified && known.availability != Availability.UNREADABLE) {
                                    timings.cached.incrementAndGet()
                                    save(known.copy(uri = uri.toString(), filename = name, paths = listOf(path), availability = Availability.AVAILABLE))
                                } else {
                                    val pendingRecord = pending[location]
                                    val trackId = known?.id ?: pendingRecord?.id ?: "local:${UUID.randomUUID()}"
                                    if (pendingRecord != null) {
                                        pending[location] = pendingRecord.copy(paths = (pendingRecord.paths + path).distinct())
                                        continue
                                    }
                                    val importedAt = known?.importedAt ?: System.currentTimeMillis()
                                    inFlight.add(location)
                                    reads.submit {
                                        val start = System.nanoTime()
                                        timings.reads.incrementAndGet()
                                        val outcome = try {
                                            Result.success(documents.audio(document, trackId, timings))
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (exception: Exception) { Result.failure(exception) }
                                        finally { timings.record(ScanStage.AUDIO, System.nanoTime() - start) }
                                        ScanAudioRead(document, path, known, trackId, outcome, importedAt)
                                    }
                                }
                            }
                        }
                        if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) complete = false
                    }
                }
                try {
                    val root = DocumentsContract.getTreeDocumentId(tree)
                    if (!subtree.contains(tree.authority, root)) walk(root, emptyList(), emptyList(), true)
                    if (complete) completed.add(source.uri) else summary = summary.copy(incomplete = true)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (exception: Exception) {
                    if (podcasts) {
                        directoriesById[source.uri] = LibraryDirectory(source.uri, source.uri, source.name, null, available = false)
                        directoriesChanged = true
                    }
                    failedSources[source.uri] = if (exception is SecurityException) Availability.ACCESS_LOST else Availability.DISCONNECTED
                    summary = summary.copy(incomplete = true, failures = summary.failures + "${source.name}: ${exception.message ?: "Source unavailable"}")
                }
            }
            reads.drain()
            // Absence is evidence only when every source covering this physical copy completed.
            val missing = original.filter { record -> !subtree.contains(record) && record.paths.isNotEmpty() && record.paths.all { path ->
                path.source in completed && record.location !in seen[path.source].orEmpty()
            } }.map { it.id }.toSet()
            val matches = relocationMatches(original, pending.values.toList(), missing)
            pending.values.forEach { record ->
                val old = matches[record.id]?.let(originalsById::get)
                save(if (old == null) record else record.copy(id = old.id, track = record.track.copy(id = old.id), importedAt = old.importedAt))
            }
            flush()
            val before = mutex.withLock {
                currentCoroutineContext().ensureActive()
                if (generation != startedGeneration) return
                mutable.value
            }
            val reconciled = before.records.map { record ->
                val observed = record.paths.any { record.location in seen[it.source].orEmpty() }
                val allMissing = record.id in missing && record.location == originalsByLocation[record.location]?.location
                when {
                    observed -> record.copy(paths = record.paths.filter { it.source !in completed || record.location in seen[it.source].orEmpty() })
                    allMissing -> {
                        if (record.availability != Availability.MISSING) summary = summary.copy(missing = summary.missing + 1)
                        record.copy(availability = Availability.MISSING)
                    }
                    record.paths.all { it.source in failedSources } -> record.copy(availability = failedSources[record.paths.first().source]!!)
                    else -> record
                }
            }
            val changed = reconciled.filter { before.byId[it.id] != it }
            val records = if (changed.isEmpty()) before.records else reconciled
            val playlists = PlaylistScan(
                startedGeneration, before, records, config.folders.mapTo(hashSetOf()) { it.uri },
                requested.mapTo(hashSetOf()) { it.uri }, completed, triggers == setOf(ScanTrigger.FOREGROUND),
                playlistDocuments
            )
            summary = playlists.read(summary)
            playlists.commit(changed, directoriesSeen, failedSources, timings)
        } catch (exception: CancellationException) { cancelled = true; summary = summary.copy(incomplete = true) }
        catch (exception: Exception) { summary = summary.copy(incomplete = true, failures = summary.failures + (exception.message ?: "Scan failed")) }
        finally {
            withContext(NonCancellable) {
                // Cancellation retains successfully read records, but reset/configuration
                // generations must never resurrect work from an obsolete scan.
                try {
                    reads.cancelAndDrainCompleted()
                    flush()
                } catch (exception: Exception) {
                    summary = summary.copy(incomplete = true, failures = summary.failures + (exception.message ?: "Scan could not save"))
                }
                mutex.withLock {
                    if (generation == startedGeneration) {
                        metadataRefreshIds.retainAll(mutable.value.byId.keys)
                        if (metadataRefreshIds.isEmpty()) metadataPrefs.edit().putInt("readerVersion", METADATA_READER_VERSION).commit()
                        val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT)
                            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(startedAt))
                        val details = "Clocarmus ${com.example.clocarmus.BuildConfig.VERSION_NAME} (${com.example.clocarmus.BuildConfig.VERSION_CODE})\n" +
                            "scanId=$scanId passId=${summary.passId} startedAt=$timestamp triggers=$triggerNames " +
                            "recordsBefore=$recordsBefore recordsAfter=${mutable.value.records.size} added=${summary.added} updated=${summary.updated} " +
                            "missing=${summary.missing} failures=${summary.failures.size}\n" +
                            "${timings.report()} incomplete=${summary.incomplete} cancelled=$cancelled"
                        val report = ScanDiagnosticReport(scanId, summary.added, details, timings.elapsedMillis)
                        mutableDiagnostics.value = mutableDiagnostics.value.retaining(report)
                        if (!diagnosticStore.save(mutableDiagnostics.value)) android.util.Log.w("ClocarmusScan", "Could not persist scan diagnostics")
                        mutable.value = mutable.value.copy(summary = summary.copy(running = false, elapsedMillis = timings.elapsedMillis, cancelled = cancelled,
                            diagnostics = details))
                        val previous = mutableCompletedScan.value?.configuration
                        if (!cancelled && (previous == null || previous.folders != config.folders ||
                                previous.exclusions != config.exclusions)) {
                            mutableCompletedScan.value = CompletedScan(config, mutable.value.records)
                        }
                    }
                }
                android.util.Log.i("ClocarmusScan", "scanId=$scanId passId=${summary.passId} triggers=$triggerNames ${timings.report()} incomplete=${summary.incomplete} cancelled=$cancelled")
            }
        }
    }
}

private data class ScanAudioRead(
    val document: AudioDocument,
    val path: LibraryPath,
    val known: LibraryRecord?,
    val trackId: String,
    val outcome: Result<Pair<TrackMenuEntry, String>>,
    val importedAt: Long
)
