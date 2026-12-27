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
    private val playlistFiles: PortablePlaylistAccess = PortablePlaylistFiles(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = LibraryDatabase(context)
    private var portableRevision = 0L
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
    private val diagnosticStore = ScanDiagnosticStore(context.getSharedPreferences("library-scan-diagnostics", 0))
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
    private val metadataPrefs = context.getSharedPreferences("library-metadata", 0)
    private val metadataRefreshIds = mutableSetOf<String>()
    private val prefs = context.getSharedPreferences("onboarding", 0)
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
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT); addAction(Intent.ACTION_MEDIA_REMOVED); addDataScheme("file")
        }
        context.registerReceiver(storageReceiver, filter)
        scope.launch {
            try {
                mutex.withLock {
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
                    val playlists = db.playlists() ?: loadPlaylists(context.getSharedPreferences("demo-playlists", 0))
                        .withoutMusic() // Preserve custom names; demo IDs never become real identities.
                    val portable = db.portablePlaylists()
                    publish(records, playlists, db.version(), ready = true, portable = portable)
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
    suspend fun close() = withContext(Dispatchers.IO) {
        // Let the scanner flush completed work before closing its database.
        scope.coroutineContext[Job]?.cancelAndJoin()
        mutex.withLock {
            prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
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
    suspend fun exportPlaylist(id: String, destination: Uri) = withContext(Dispatchers.IO) {
        state.first { it.ready }
        mutex.withLock {
            val snapshot = mutable.value
            val portable = snapshot.portablePlaylists.firstOrNull { it.id == id }
            val custom = snapshot.playlists.custom.firstOrNull { it.id == id }
            check(portable != null || custom != null || id == FAVORITES) { "This playlist is no longer available." }
            val documentId = destination.playlistDocumentId()
            val location = documentId?.let { documentLocation(destination, it) }
            check(location == null || snapshot.portablePlaylists.none { it.location == location }) {
                "Choose a new playlist file."
            }
            val roots = loadOnboarding(prefs).folders.associate { it.uri to playlistRoot(it.uri) }
            val target = playlistDestination(context.contentResolver, destination, documentId)
            val entries = if (portable == null) {
                snapshot.playlists.trackIds(id).map { trackId ->
                    exportTrackReference(target, snapshot.byId[trackId], roots)
                }
            } else {
                val root = playlistRoot(portable.source)
                portable.document.paths.mapIndexed { index, path ->
                    val track = portable.trackIds.getOrNull(index)?.let(snapshot.byId::get)
                    exportTrackReference(target, track, roots, root, portable.directory.names, path)
                }
            }
            val bytes = entries.joinToString("\n", postfix = if (entries.isEmpty()) "" else "\n").toByteArray(Charsets.UTF_8)
            playlistFiles.export(destination, bytes)
        }
    }

    suspend fun editPortablePlaylist(edit: PortablePlaylistEdit) = withContext(Dispatchers.IO + NonCancellable) {
        mutex.withLock {
            val config = loadOnboarding(prefs)
            val snapshot = mutable.value
            check(snapshot.ready && !config.resetPending && config.folders == configuration.folders &&
                config.exclusions == configuration.exclusions && config.folders.any { it.uri == edit.source }) {
                "The library folders changed. Rescan and try again."
            }
            check(playlistFiles.hasWriteGrant(edit.source)) { "Write access to this library folder is required." }
            try {
                val updated = applyPortableEdit(snapshot, edit, config)
                val version = db.commit(emptyList(), emptyList(), snapshot.playlists,
                    portableBefore = snapshot.portablePlaylists, portableAfter = updated)
                mutable.value = snapshot.copy(portablePlaylists = updated, version = version)
                db.clearPlaylistWrite(edit.playlist.id)
            } finally {
                // Traversal that started before this mutation must not publish an obsolete
                // list of files. A follow-up also checks provider changes and failed writes.
                portableRevision++
                refresh(edit.source)
            }
        }
    }

    private fun applyPortableEdit(
        snapshot: LibrarySnapshot, edit: PortablePlaylistEdit, config: OnboardingState
    ): List<PortablePlaylist> {
        val sources = config.folders.mapTo(hashSetOf()) { it.uri }
        val root = playlistRoot(edit.source)
        val candidates = playlistTrackPaths(snapshot.records, sources)
        val index = PlaylistPaths(candidates)
        fun relative(track: String, parent: List<String>): String =
            checkNotNull(index.relative(root, parent, track, candidates)) { "Choose an accessible track on the same storage volume or in this library folder." }
        fun resolved(playlist: PortablePlaylist, document: PlaylistDocument) = playlist.copy(
            document = document, trackIds = document.paths.map { index.resolve(root, playlist.directory.names, it) },
            available = true, interruptedWrite = false
        )
        val playlist = snapshot.portablePlaylists.firstOrNull { it.id == edit.playlist.id }
        check(playlist != null && playlist.available && playlist.source == edit.source &&
            playlist.uri == edit.playlist.uri && playlist.document == edit.playlist.document) {
            "The playlist is unavailable or changed. Reopen it and try again."
        }
        val uri = Uri.parse(playlist.uri)
        val original = playlist.document.bytes()
        val disk = playlistFiles.read(uri)
        if (edit is PortablePlaylistEdit.Restore) {
            val journal = checkNotNull(db.playlistWrite(playlist.id)) { "There is no interrupted save to restore." }
            check(journal.isInterrupted(disk)) { "The playlist file changed. Rescan and check its contents." }
            playlistFiles.write(uri, disk, journal.original) {
                db.beginPlaylistWrite(playlist.id, journal.original, disk, journal.original)
            }
            val restored = resolved(playlist, PlaylistDocument.parse(journal.original, playlist.filename))
            return snapshot.portablePlaylists.map { if (it.id == restored.id) restored else it }
        }
        check(!playlist.interruptedWrite) { "Restore the interrupted save before editing this playlist." }
        check(disk.contentEquals(original)) { "The playlist changed in storage. Rescan and try again." }
        if (edit is PortablePlaylistEdit.Delete) {
            playlistFiles.delete(uri)
            return snapshot.portablePlaylists.filterNot { it.id == playlist.id }
        }
        val document = when (edit) {
            is PortablePlaylistEdit.Add -> playlist.document.append(relative(edit.trackId, playlist.directory.names))
            is PortablePlaylistEdit.Remove -> playlist.document.remove(edit.index)
            is PortablePlaylistEdit.Move -> playlist.document.move(edit.from, edit.to)
            else -> error("Unsupported playlist edit")
        }
        val bytes = document.bytes()
        playlistFiles.write(uri, original, bytes) { db.beginPlaylistWrite(playlist.id, original, original, bytes) }
        val updated = resolved(playlist, PlaylistDocument.parse(bytes, playlist.filename))
        return snapshot.portablePlaylists.map { if (it.id == updated.id) updated else it }
    }

    private fun readPortableFile(file: PlaylistFile, previous: PortablePlaylist?, tracks: PlaylistPaths): PortablePlaylist {
        val actual = playlistFiles.read(file.uri)
        val journal = db.playlistWrite(file.id)
        val interrupted = journal?.isInterrupted(actual) == true
        val document = PlaylistDocument.parse(if (interrupted) journal!!.original else actual, file.name)
        val root = playlistRoot(file.directory.source)
        val ids = document.paths.map { tracks.resolve(root, file.directory.names, it) }
        if (journal != null && !interrupted) db.clearPlaylistWrite(file.id)
        val next = PortablePlaylist(file.directory.source, file.uri.toString(), file.location, file.name,
            file.directory, document, ids, interruptedWrite = interrupted)
        return previous?.takeIf { it == next } ?: next
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        mutex.withLock {
            generation++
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
        mutex.withLock {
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
        portable: List<PortablePlaylist> = mutable.value.portablePlaylists
    ) {
        val entries = linkedMapOf<String, FolderEntry>()
        val tracks = mutableListOf<FolderEntry>()
        val filteredOut = hashSetOf<String>()
        directoryCache.forEach { entries[it.id] = FolderEntry(it.id, it.name, it.parent, available = it.available) }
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
        mutable.value = mutable.value.withTracks(records, filteredOut).copy(
            playlists = playlists, version = version, ready = ready, portablePlaylists = portable,
            folders = filteredFolderTree(paths, tracks, folderFilter, configuration.exclusions),
            folderFilter = folderFilter, filterFolders = paths.filter { it.path.source == folderFilter.source }
        )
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
        val startedGeneration: Long
        val startedPortableRevision: Long
        val config = loadOnboarding(prefs)
        val configChanged = configuration.folders != config.folders || configuration.exclusions != config.exclusions
        mutex.withLock {
            if (config.resetPending) return
            configuration = config
            val previousFilter = folderFilter
            folderFilter = readFolderFilter(config)
            generation++
            startedGeneration = generation
            startedPortableRevision = portableRevision
            val before = mutable.value
            val retained = before.records.mapNotNull { record ->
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
        }
        context.contentResolver.let { resolver -> observers.forEach { runCatching { resolver.unregisterContentObserver(it) } }; observers.clear() }
        config.folders.forEach { source ->
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { refresh(source.uri, ScanTrigger.PROVIDER) }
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
            mutex.withLock {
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
                    known?.importedAt ?: result.importedAt, listOf(path))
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
                            } else if (includeAudio && isPlaylistFile(name)) {
                                val file = PlaylistFile(uri, documentLocation(tree, docId), name,
                                    LibraryPath(source.uri, directories, names))
                                playlistDocuments += file
                            } else if (includeAudio && !isPlaylistFile(name) && (audioCandidate(name, mime) || documentLocation(tree, docId) in originalsByLocation)) {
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
                    walk(DocumentsContract.getTreeDocumentId(tree), emptyList(), emptyList(), true)
                    if (complete) completed.add(source.uri) else summary = summary.copy(incomplete = true)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (exception: Exception) {
                    failedSources[source.uri] = if (exception is SecurityException) Availability.ACCESS_LOST else Availability.DISCONNECTED
                    summary = summary.copy(incomplete = true, failures = summary.failures + "${source.name}: ${exception.message ?: "Source unavailable"}")
                }
            }
            reads.drain()
            // Absence is evidence only when every source covering this physical copy completed.
            val missing = original.filter { record -> record.paths.isNotEmpty() && record.paths.all { path ->
                path.source in completed && record.location !in seen[path.source].orEmpty()
            } }.map { it.id }.toSet()
            val matches = relocationMatches(original, pending.values.toList(), missing)
            pending.values.forEach { record ->
                val old = matches[record.id]?.let(originalsById::get)
                save(if (old == null) record else record.copy(id = old.id, track = record.track.copy(id = old.id), importedAt = old.importedAt))
            }
            flush()
            mutex.withLock {
                currentCoroutineContext().ensureActive()
                if (generation != startedGeneration) return
                val before = mutable.value
                val reconciled = before.records.map { record ->
                    val observed = record.paths.any { record.location in seen[it.source].orEmpty() }
                    val allMissing = record.id in missing && record.location == originalsByLocation[record.location]?.location
                    when {
                        observed -> record.copy(paths = record.paths.filter { it.source !in completed || record.location in seen[it.source].orEmpty() })
                        allMissing -> { if (record.availability != Availability.MISSING) summary = summary.copy(missing = summary.missing + 1); record.copy(availability = Availability.MISSING) }
                        record.paths.all { it.source in failedSources } -> record.copy(availability = failedSources[record.paths.first().source]!!)
                        else -> record
                    }
                }
                directoryCache = directoryCache.filter { it.source !in completed || it.id in directoriesSeen }
                    .map { if (it.source in failedSources) it.copy(available = false) else it }
                val changed = reconciled.filter { before.byId[it.id] != it }
                val portable = if (startedPortableRevision != portableRevision ||
                    (before.portablePlaylists.isEmpty() && playlistDocuments.isEmpty())) before.portablePlaylists else {
                    val sources = config.folders.mapTo(hashSetOf()) { it.uri }
                    val failed = requested.mapTo(hashSetOf()) { it.uri } - completed
                    val previous = before.portablePlaylists.associateBy { it.id }
                    val observed = playlistDocuments.groupBy { it.id }
                    val readable = observed.values.map { files -> files.filter { it.directory.source in completed } }
                        .filter { it.isNotEmpty() }
                    val readFailures = hashSetOf<String>()
                    val tracks = PlaylistPaths(playlistTrackPaths(reconciled, sources - failed))
                    val scanned = readable.map { accesses ->
                        val first = accesses.first()
                        val old = previous[first.id]
                        var loaded: PortablePlaylist? = null
                        for (file in accesses.sortedBy { it.directory.source != old?.source }) {
                            currentCoroutineContext().ensureActive()
                            try {
                                loaded = readPortableFile(file, old, tracks)
                                break
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (exception: Exception) {
                                readFailures += file.directory.source
                                summary = summary.copy(incomplete = true,
                                    failures = summary.failures + "${file.name}: ${exception.message ?: "Playlist unavailable"}")
                            }
                        }
                        when {
                            loaded == null -> old?.copy(available = false) ?: PortablePlaylist(
                                first.directory.source, first.uri.toString(), first.location, first.name, first.directory,
                                PlaylistDocument.parse(byteArrayOf(), first.name), emptyList(), available = false)
                            old?.available == true && requested.none { it.uri == old.source } ->
                                loaded.copy(source = old.source, uri = old.uri, directory = old.directory)
                            else -> loaded
                        }
                    }.associateBy { it.id }
                    val kept = previous.values.mapNotNull { old ->
                        when {
                            old.id in scanned -> null
                            old.source in failed || old.id in observed -> old.copy(available = false)
                            old.source in completed && old.source !in readFailures -> null
                            old.available -> {
                                val root = playlistRoot(old.source)
                                old.copy(trackIds = old.document.paths.map { tracks.resolve(root, old.directory.names, it) })
                            }
                            else -> old
                        }
                    }
                    (kept + scanned.values).sortedBy { it.id }
                }
                val version = timings.measure(ScanStage.COMMIT) {
                    db.commit(changed, emptyList(), before.playlists, directoryCache, before.portablePlaylists, portable)
                }
                if (version != before.version) timings.measure(ScanStage.PUBLISH) {
                    publish(if (changed.isEmpty()) before.records else reconciled, before.playlists, version, portable = portable)
                }
            }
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
