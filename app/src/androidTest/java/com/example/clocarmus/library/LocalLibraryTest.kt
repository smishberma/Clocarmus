@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package com.example.clocarmus.library

import android.content.Context
import android.content.ContextWrapper
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import android.test.InstrumentationTestCase
import androidx.activity.compose.setContent
import com.example.clocarmus.ui.player.*
import com.example.clocarmus.ui.startup.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

/** Uses real SQLite and an injected document provider boundary. No changes to personal app state. */
class LocalLibraryTest : InstrumentationTestCase() {
    private lateinit var context: Context
    private lateinit var repository: LocalLibrary
    private lateinit var access: FakeDocuments
    private val source = "content://test.documents/tree/music"
    override fun setUp() {
        super.setUp()
        val target = instrumentation.targetContext
        context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(target.cacheDir, "test-$name")
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?, errorHandler: android.database.DatabaseErrorHandler?) =
                android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?) =
                android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences("library-test-$name", mode)
            override fun getFilesDir() = File(target.cacheDir, "library-test-files").apply { mkdirs() }
        }
        context.filesDir.deleteRecursively()
        context.getDatabasePath("local-library.db").delete()
        context.getSharedPreferences("onboarding", 0).edit().clear().commit()
        context.getSharedPreferences("library-metadata", 0).edit().clear().commit()
        context.getSharedPreferences("library-scan-diagnostics", 0).edit().clear().commit()
        access = FakeDocuments()
        saveOnboarding(context.getSharedPreferences("onboarding", 0), OnboardingState(completed = true,
            folders = listOf(OnboardingFolder(source, "Music", "Test music"))))
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.size == 1 && repository.completedScan.value != null }
    }
    override fun tearDown() {
        runBlocking { repository.close() }
        context.getDatabasePath("local-library.db").delete()
        context.getSharedPreferences("onboarding", 0).edit().clear().commit()
        context.filesDir.deleteRecursively()
        context.getSharedPreferences("library-scan-diagnostics", 0).edit().clear().commit()
        super.tearDown()
    }
    private fun awaitIdle(timeoutMillis: Long = 15000, condition: (LibrarySnapshot) -> Boolean = { true }) = runBlocking {
        withTimeout(timeoutMillis) {
            while (true) {
                val snapshot = repository.state.value
                if (snapshot.ready && !snapshot.summary.running && condition(snapshot)) break
                delay(20)
            }
        }
    }
    private fun refresh() {
        val queries = access.queries
        repository.refresh()
        awaitIdle { access.queries > queries }
    }

    fun testPodcastFolderExcludesIndexedMusicAndRetainsEpisodeIdentityAcrossDirectoryChanges() = runBlocking {
        access.nested = true
        access.extraFiles = 1
        val oldPass = repository.state.value.summary.passId
        repository.refresh()
        awaitIdle { it.summary.passId > oldPass && it.tracks.size == 2 }
        val track = repository.state.value.records.first { it.filename == "song.wav" }
        val podcastPrefs = context.getSharedPreferences(PODCAST_DIRECTORY_PREFS, 0)
        fun select(id: String) = saveOnboarding(podcastPrefs, OnboardingState(completed = true,
            folders = listOf(OnboardingFolder("content://test.documents/tree/$id", id, "Test"))))
        context.getDatabasePath("podcast-library.db").delete()
        select("sub")
        val podcasts = LocalLibrary(context, access, podcasts = true)
        suspend fun settled(condition: (LibrarySnapshot) -> Boolean): LibrarySnapshot = withTimeout(15_000) {
            podcasts.state.first { it.ready && !it.summary.running && condition(it) }
        }
        try {
            awaitIdle { track.id !in it.tracksById && it.indexedTrackCount == 1 }
            val episode = settled { it.tracks.any { episode -> episode.available } }.tracks.single()
            assertEquals("Unknown", episode.artist)
            assertTrue(podcasts.state.value.portablePlaylists.isEmpty())
            podcasts.editPlaylists { it.add(FAVORITES, episode.id, 10) }

            access.fail = true
            podcasts.refresh()
            assertEquals(episode.id, settled { it.summary.incomplete }.tracks.single().id)
            assertFalse(podcasts.state.value.tracks.single().available)
            access.fail = false
            access.file = "second-directory"
            select("other")
            settled { snapshot -> snapshot.tracks.any { it.title == "second-directory.wav" && it.available } }
            assertFalse(podcasts.state.value.tracksById.getValue(episode.id).available)

            access.file = "song"
            select("sub")
            val restored = settled { it.tracksById[episode.id]?.available == true }
            assertTrue(restored.playlists.contains(FAVORITES, episode.id))
            assertFalse(repository.state.value.tracksById.containsKey(track.id))
        } finally {
            podcasts.close()
            podcastPrefs.edit().clear().commit()
            context.getDatabasePath("podcast-library.db").delete()
        }
    }

    fun testImportDiagnosticsSurviveCachedRefreshRestartAndLaterImports() {
        val first = repository.diagnostics.value.firstImport!!
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        assertTrue(first.text.startsWith("Clocarmus ${installed.versionName} (${installed.versionCode})\n"))
        assertTrue(first.text.contains("added=1"))
        assertTrue(first.text.contains("STARTUP"))
        repository.refresh(trigger = ScanTrigger.FOREGROUND)
        awaitIdle { repository.diagnostics.value.latestScan?.id != first.id }
        val cached = repository.diagnostics.value.latestScan!!
        assertTrue(cached.text.contains("FOREGROUND"))
        assertTrue(cached.text.contains("reads=0 cached=1"))
        assertEquals(first, repository.diagnostics.value.firstImport)
        assertEquals(first, repository.diagnostics.value.latestImport)
        runBlocking { repository.close() }
        repository = LocalLibrary(context, access)
        awaitIdle { repository.diagnostics.value.latestScan?.id != cached.id }
        assertEquals(first, repository.diagnostics.value.firstImport)
        assertTrue(repository.diagnostics.value.exportText().contains(first.text))
        access.extraFiles = 3
        refresh()
        val latestImport = repository.diagnostics.value.latestImport!!
        assertEquals(3, latestImport.added)
        assertEquals(first, repository.diagnostics.value.firstImport)
        refresh()
        assertEquals(latestImport, repository.diagnostics.value.latestImport)
        runBlocking { repository.reset() }
        assertEquals(ScanDiagnosticHistory(), repository.diagnostics.value)
        assertEquals(ScanDiagnosticHistory(), ScanDiagnosticStore(context.getSharedPreferences("library-scan-diagnostics", 0)).load())
    }

    fun testCoalescedScanTriggersDescribeFollowupRatherThanActivePass() = runBlocking {
        access.modified++
        access.slow = true
        val reads = access.reads
        repository.refresh(trigger = ScanTrigger.MANUAL)
        withTimeout(5000) { while (access.reads == reads) delay(10) }
        repository.refresh(trigger = ScanTrigger.FOREGROUND)
        repository.refresh(trigger = ScanTrigger.PROVIDER)
        access.slow = false
        awaitIdle {
            val text = repository.diagnostics.value.latestScan?.text.orEmpty()
            text.contains("FOREGROUND") && text.contains("PROVIDER")
        }
        val text = repository.diagnostics.value.latestScan!!.text
        assertFalse(text.contains("MANUAL"))
        assertTrue(text.contains("reads=0 cached=1"))
        Unit
    }

    fun testOnboardingScreenWaitsBeyondTimeoutCancelsAndRetriesToSuccess() {
        access.modified++
        access.slow = true
        val completions = java.util.concurrent.atomic.AtomicInteger()
        val activity = showOnboardingScan { completions.incrementAndGet() }
        try {
            awaitScanText("Scanning music…")
            Thread.sleep(10_500)
            assertEquals(0, completions.get())
            clickScanText("CANCEL")
            awaitScanText("Scan cancelled")
            assertEquals(0, completions.get())
            clickScanText("RESCAN")
            awaitScanText("Scanning music…")
            access.slow = false
            runBlocking { withTimeout(10000) { while (completions.get() == 0) delay(20) } }
            assertEquals(1, completions.get())
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    fun testOnboardingCancelledContinueUsesDurableImports() {
        access.modified++
        access.slow = true
        val completions = java.util.concurrent.atomic.AtomicInteger()
        var imported = 0
        val activity = showOnboardingScan { records -> imported = records.size; completions.incrementAndGet() }
        try {
            awaitScanText("Scanning music…")
            clickScanText("CANCEL")
            awaitScanText("Scan cancelled")
            clickScanText("CONTINUE")
            runBlocking { withTimeout(5000) { while (completions.get() == 0) delay(20) } }
            assertEquals(1, completions.get())
            assertEquals(1, imported)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    private fun showOnboardingScan(onFinish: (List<LibraryRecord>) -> Unit): com.example.clocarmus.MainActivity {
        // Register automation before creating the Compose view, and include all
        // relevant nodes/windows when inspecting failures.
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val activity = instrumentation.startActivitySync(android.content.Intent(instrumentation.targetContext,
            com.example.clocarmus.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("reference_preview", true).putExtra("welcome_preview", "scan")) as com.example.clocarmus.MainActivity
        instrumentation.runOnMainSync {
            activity.setContent {
                com.example.clocarmus.ui.theme.ClocarmusTheme {
                    WelcomeScanGate(false, null, repository) { onFinish(it) }
                }
            }
        }
        return activity
    }

    private fun scanNode(text: String): android.view.accessibility.AccessibilityNodeInfo? {
        fun find(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
            if (node.text?.toString() == text) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { child -> find(child)?.let { return it } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }

    private fun awaitScanText(text: String) {
        repeat(100) { if (scanNode(text) != null) return; Thread.sleep(50) }
        fun labels(node: android.view.accessibility.AccessibilityNodeInfo): List<String> =
            listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::labels).orEmpty() }
        fail("Missing onboarding text: $text; visible semantics: " +
            instrumentation.uiAutomation.rootInActiveWindow?.let(::labels).orEmpty())
    }

    private fun clickScanText(text: String) {
        awaitScanText(text)
        var node = scanNode(text)
        while (node != null && !node.isClickable) node = node.parent
        assertTrue("Action must be clickable: $text", node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    fun testOnboardingPassSurvivesReattachmentAndRetrySettlesCancellation() {
        access.modified++
        access.slow = true
        val pass = repository.onboardingScan()
        runBlocking { withTimeout(5000) { while (!repository.state.value.summary.running) delay(10) } }
        assertEquals(pass, repository.onboardingScan())
        repository.cancel()
        awaitIdle { it.summary.passId >= pass }
        assertTrue(repository.state.value.summary.cancelled)
        assertTrue(repository.state.value.summary.incomplete)
        assertEquals(1, repository.state.value.records.size)
        assertEquals(pass, repository.onboardingScan())
        access.slow = false
        val retry = repository.onboardingScan(retry = true)
        assertTrue(retry > pass)
        awaitIdle { it.summary.passId >= retry }
        assertFalse(repository.state.value.summary.cancelled)
        assertFalse(repository.state.value.summary.incomplete)
        assertEquals(1, repository.state.value.records.size)
    }

    fun testMetadataOnlyIdentityWithMissingProviderTimestampsNeverGuessesMoves() {
        val original = repository.state.value.records.single()
        runBlocking { repository.editPlaylists { it.add(FAVORITES, original.id, 10) } }
        access.fingerprints = false
        access.modified = 0
        access.extraFiles = 8
        refresh()
        assertEquals(9, repository.state.value.records.size)
        assertEquals(9, repository.state.value.records.map { it.id }.toSet().size)
        assertEquals(original.id, repository.state.value.records.single { it.filename == "song.wav" }.id)
        val cached = repository.state.value
        val reads = access.reads
        refresh()
        // Unknown timestamps cannot establish unchanged content, but rereading tags
        // must not hash files, merge empty fingerprints or rewrite unchanged rows.
        assertEquals(reads + 9, access.reads)
        assertEquals(cached.version, repository.state.value.version)
        access.file = "moved"
        refresh()
        val moved = repository.state.value.records.single { it.filename == "moved.wav" }
        assertFalse(original.id == moved.id)
        assertEquals(Availability.MISSING, repository.state.value.byId[original.id]!!.availability)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        assertFalse(repository.state.value.playlists.contains(FAVORITES, moved.id))
    }

    fun testSharedArtworkIsWrittenOnceAndCancelledWorkLeavesNoPartialFile() = runBlocking {
        val bitmap = android.graphics.Bitmap.createBitmap(1200, 1200, android.graphics.Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().use { output ->
            bitmap.eraseColor(android.graphics.Color.BLUE)
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
        bitmap.recycle()
        val paths = (0 until 16).map {
            async(Dispatchers.IO) { cacheEmbeddedArtwork(context, bytes) { } }
        }.awaitAll()
        assertEquals(1, paths.toSet().size)
        val file = File(paths.first()!!)
        val decoded = android.graphics.BitmapFactory.decodeFile(file.path)
        assertTrue(maxOf(decoded.width, decoded.height) <= 768)
        decoded.recycle()
        assertTrue(file.setLastModified(10000))
        assertEquals(file.path, cacheEmbeddedArtwork(context, bytes) { })
        assertEquals(10000L, file.lastModified())
        file.delete()
        var checks = 0
        try {
            cacheEmbeddedArtwork(context, bytes) { if (++checks == 4) throw CancellationException("Test cancellation before rename") }
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
        assertTrue(File(context.filesDir, "artwork").listFiles().orEmpty().isEmpty())
        Unit
    }

    fun testRealMetadata1470TrackColdAndWarmScan() {
        runBlocking { repository.close() }
        context.getDatabasePath("local-library.db").delete()
        val corpus = File(context.filesDir, "scan-corpus").apply { mkdirs() }
        val fixtures = listOf("id3-recording-release.mp3", "full-release-date.flac")
            .map { name -> instrumentation.context.assets.open(name).use { it.readBytes() } }
        val files = (0 until 1470).map { index ->
            File(corpus, "track-$index.${if (index % 2 == 0) "mp3" else "flac"}").apply { writeBytes(fixtures[index % 2]) }
        }
        val byName = files.associateBy { it.name }
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val queries = java.util.concurrent.atomic.AtomicInteger()
        val documents = object : DocumentAccess {
            override fun children(tree: Uri, id: String): MatrixCursor {
                queries.incrementAndGet()
                return MatrixCursor(arrayOf("id", "name", "mime", "size", "modified")).apply {
                    files.forEachIndexed { index, file ->
                        addRow(arrayOf("track-$index", file.name, "audio/${file.extension}", file.length(), 1L))
                    }
                }
            }
            override suspend fun audio(document: AudioDocument, id: String) = audio(document, id, ScanTimings())
            override suspend fun audio(document: AudioDocument, id: String, timings: ScanTimings): Pair<TrackMenuEntry, String> {
                reads.incrementAndGet()
                return readAudio(context, document.copy(uri = Uri.fromFile(byName.getValue(document.name))), id, timings)
            }
        }
        repository = LocalLibrary(context, documents)
        awaitIdle(timeoutMillis = 90000) { repository.completedScan.value != null }
        val imported = repository.state.value
        assertEquals(1470, imported.records.size)
        assertEquals(1470, reads.get())
        assertEquals(1470, imported.playlists.imported.size)
        assertTrue(imported.records.all { it.fingerprint.isEmpty() && it.track.year in setOf("2004", "2007") })
        val previousQueries = queries.get()
        repository.refresh()
        awaitIdle { queries.get() > previousQueries }
        assertEquals(1470, reads.get())
        assertEquals(imported.version, repository.state.value.version)
        android.util.Log.i("ScannerPerformance", "1470 real MP3/FLAC metadata reads (short generated fixtures, local files): cold=${imported.summary.elapsedMillis}ms warm=${repository.state.value.summary.elapsedMillis}ms")
    }
    fun testBatchedImportAndUnchangedRefreshAvoidDatabaseWrites() {
        startWriteAudit()
        access.extraFiles = 512
        val version = repository.state.value.version
        val started = android.os.SystemClock.elapsedRealtime()
        refresh()
        val importMs = android.os.SystemClock.elapsedRealtime() - started
        val imported = repository.state.value
        assertEquals(513, imported.records.size)
        assertEquals(512, imported.summary.added)
        assertEquals(513, imported.playlists.imported.size)
        assertEquals(512L, writes("tracks"))
        assertEquals(0L, writes("directories"))
        assertTrue("Expected batched commits, got ${imported.version - version}", imported.version - version < 128)
        val totalWrites = writes()
        val reads = access.reads
        val refreshStarted = android.os.SystemClock.elapsedRealtime()
        refresh()
        val refreshMs = android.os.SystemClock.elapsedRealtime() - refreshStarted
        assertEquals(reads, access.reads)
        assertEquals(totalWrites, writes())
        assertEquals(imported.version, repository.state.value.version)
        assertSame(imported.records, repository.state.value.records)
        assertSame(imported.byId, repository.state.value.byId)
        assertSame(imported.tracks, repository.state.value.tracks)
        assertSame(imported.tracksById, repository.state.value.tracksById)
        android.util.Log.i("ScannerPerformance", "512 new files: ${importMs}ms, ${imported.version - version} commits; unchanged 513 files: ${refreshMs}ms, zero writes")

        access.changedFile = "extra-300"
        refresh()
        assertEquals(reads + 1, access.reads)
        assertEquals(513L, writes("tracks"))
        assertEquals(0L, writes("directories"))
        assertEquals(1, repository.state.value.summary.updated)
        val updated = repository.state.value.records.single { it.filename == "extra-300.wav" }
        val old = imported.records.single { it.id == updated.id }
        assertSame(updated, repository.state.value.byId[updated.id])
        assertNotSame(imported.tracksById, repository.state.value.tracksById)
        assertEquals(old.importedAt, updated.importedAt)
        assertEquals(imported.playlists, repository.state.value.playlists)
    }

    fun testDirectoryChangesOnlyWriteChangedDirectories() {
        startWriteAudit()
        val before = repository.state.value
        access.emptyFolders = 40
        refresh()
        assertNotSame(before.folders, repository.state.value.folders)
        assertSame(before.tracksById, repository.state.value.tracksById)
        assertSame(before.byId, repository.state.value.byId)
        assertEquals(40L, writes("directories"))
        assertEquals(0L, writes("tracks"))
        val totalWrites = writes()
        refresh()
        assertEquals(totalWrites, writes())
        access.emptyFolders = 39
        refresh()
        assertEquals(41L, writes("directories"))
        assertEquals(0L, writes("tracks"))
    }

    fun testCancellationFlushesCompletedBatchAndKeepsConcurrentPlaylistEdit() {
        val original = repository.state.value.records.single()
        access.extraFiles = 10
        access.blockFile = "extra-5"
        repository.refresh()
        awaitBlocked()
        runBlocking { repository.editPlaylists { it.add(FAVORITES, original.id, 10) } }
        repository.cancel()
        awaitIdle { it.summary.incomplete && it.records.size == 6 }
        assertEquals(5, repository.state.value.summary.added)
        val retainedImport = repository.diagnostics.value.latestImport!!
        assertEquals(5, retainedImport.added)
        assertTrue(retainedImport.text.contains("cancelled=true"))
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        runBlocking { repository.close() }
        access.fail = true
        repository = LocalLibrary(context, access)
        awaitIdle { repository.completedScan.value != null }
        assertEquals(6, repository.state.value.records.size)
        assertEquals(6, repository.state.value.playlists.imported.size)
        assertEquals(retainedImport, repository.diagnostics.value.latestImport)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
    }

    fun testResetDiscardsUncommittedBatch() {
        access.extraFiles = 10
        access.blockFile = "extra-5"
        repository.refresh()
        awaitBlocked()
        val prefs = context.getSharedPreferences("onboarding", 0)
        saveOnboarding(prefs, loadOnboarding(prefs).copy(folders = emptyList(), resetPending = true))
        runBlocking { repository.reset(); repository.close() }
        repository = LocalLibrary(context, access)
        awaitIdle()
        assertTrue(repository.state.value.records.isEmpty())
        assertTrue(repository.state.value.playlists.imported.isEmpty())
        assertEquals(ScanDiagnosticHistory(), repository.diagnostics.value)
    }

    fun testLoadingCursorNeverConfirmsAbsence() {
        access.file = null
        access.loading = true
        refresh()
        assertTrue(repository.state.value.summary.incomplete)
        assertEquals(Availability.AVAILABLE, repository.state.value.records.single().availability)
    }

    fun testAmbiguousCopiesStaySeparateAndOverlappingRefreshDoesNotRewriteThem() {
        val original = repository.state.value.records.single()
        runBlocking {
            repository.editPlaylists { it.add(FAVORITES, original.id, 10) }
            repository.close()
        }
        access.file = null
        access.extraFiles = 2
        access.duplicateContent = true
        val prefs = context.getSharedPreferences("onboarding", 0)
        val other = "content://test.documents/tree/other"
        saveOnboarding(prefs, loadOnboarding(prefs).add(OnboardingFolder(other, "Other", "Other")))
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.size == 3 && it.records.count { record -> record.paths.size == 2 } == 2 }
        val copies = repository.state.value.records.filter { it.id != original.id }
        assertEquals(2, copies.map { it.id }.toSet().size)
        assertEquals(Availability.MISSING, repository.state.value.byId[original.id]!!.availability)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        assertEquals(3, access.reads)
        startWriteAudit()
        refresh()
        assertEquals(0L, writes())
        assertEquals(3, access.reads)
    }

    fun testFailedTransactionRollsBackRecordsAndDoesNotAdvanceCachedState() {
        val original = repository.state.value.records.single()
        runBlocking { repository.close() }
        val database = LibraryDatabase(context)
        try {
            val version = database.version()
            val playlists = database.playlists()!!
            val directories = database.directories()
            val changed = original.copy(filename = "changed.wav")
            database.writableDatabase.execSQL("CREATE TRIGGER fail_scan BEFORE UPDATE ON state BEGIN SELECT RAISE(ABORT, 'Simulated write failure'); END")
            try {
                database.commit(listOf(changed), emptyList(), playlists, emptyList())
                fail("Commit should fail")
            } catch (_: android.database.sqlite.SQLiteException) { }
            assertEquals(version, database.version())
            assertEquals(original, database.records().single())
            database.writableDatabase.execSQL("DROP TRIGGER fail_scan")
            database.commit(listOf(changed), emptyList(), playlists, emptyList())
            assertEquals(version + 1, database.version())
            assertEquals(changed, database.records().single())
            assertTrue(database.directories().isEmpty())
            assertTrue(directories.isNotEmpty())
        } finally { database.close() }
        repository = LocalLibrary(context, access)
        awaitIdle { repository.completedScan.value != null }
    }

    private fun awaitBlocked() = runBlocking {
        withTimeout(5000) { while (!access.blocked) delay(10) }
    }

    private fun startWriteAudit() {
        android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("local-library.db").path, null, 0).use { db ->
            db.execSQL("CREATE TABLE scan_writes (kind TEXT NOT NULL)")
            for (table in listOf("tracks", "directories", "state")) {
                for (operation in listOf("INSERT", "UPDATE", "DELETE")) {
                    db.execSQL("CREATE TRIGGER audit_${table}_$operation AFTER $operation ON $table BEGIN INSERT INTO scan_writes VALUES ('$table'); END")
                }
            }
        }
    }

    private fun writes(table: String? = null): Long =
        android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("local-library.db").path, null, 0).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM scan_writes" + if (table == null) "" else " WHERE kind=?",
                table?.let { arrayOf(it) }).use { cursor -> cursor.moveToFirst(); cursor.getLong(0) }
        }
    fun testIncrementalRefreshRenameAndDurableMemberships() {
        val old = repository.state.value.records.single()
        assertEquals(1, access.reads)
        runBlocking { repository.editPlaylists { it.add(FAVORITES, old.id, 10) } }
        refresh()
        assertEquals(1, access.reads)
        access.file = "renamed"
        refresh()
        val renamed = repository.state.value.records.single()
        assertEquals(old.id, renamed.id)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, old.id))
        runBlocking { repository.close() }
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.location?.endsWith("renamed") == true }
        assertTrue(repository.state.value.playlists.contains(FAVORITES, old.id))
    }
    fun testIncompleteTraversalNeverConfirmsMissingAndCleanupRevalidates() {
        val id = repository.state.value.records.single().id
        access.fail = true
        refresh()
        assertEquals(Availability.DISCONNECTED, repository.state.value.records.single().availability)
        runBlocking { repository.removeMissing(setOf(id)) }
        assertEquals(1, repository.state.value.records.size)
        access.fail = false
        access.file = null
        refresh()
        assertEquals(Availability.MISSING, repository.state.value.records.single().availability)
        runBlocking { repository.removeMissing(setOf(id)) }
        assertTrue(repository.state.value.records.isEmpty())
    }
    fun testPlaylistDropPersistsOrderAlongsideRecentPlayback() {
        access.extraFiles = 2
        refresh()
        val before = repository.state.value
        val tracks = before.tracks
        assertEquals(3, tracks.size)
        val ids = tracks.map { it.id }
        runBlocking { repository.editPlaylists { it.create("Trip") } }
        val playlist = repository.state.value.playlists.custom.single().id
        runBlocking {
            repository.editPlaylists { library ->
                ids.fold(library) { updated, id -> updated.add(playlist, id, 1) }
            }
            repository.editPlaylists { it.playbackStarted(tracks[1], 2) }
            repository.editPlaylists { it.movePlaylistTrack(playlist, ids[0], ids[2]) }
            val edited = repository.state.value
            assertTrue(edited.version > before.version)
            assertSame(before.folders, edited.folders)
            assertSame(before.byId, edited.byId)
            assertSame(before.tracks, edited.tracks)
            assertSame(before.tracksById, edited.tracksById)
            repository.close()
        }
        repository = LocalLibrary(context, access)
        awaitIdle { repository.completedScan.value != null }
        val saved = repository.state.value.playlists
        assertEquals(ids.drop(1) + ids.first(), saved.trackIds(playlist))
        assertEquals(listOf(ids[1]), saved.trackIds(RECENT_PLAYED))
    }

    fun testDisconnectedDriveRetainsIdentityAndPlaylistsAcrossRestartAndReconnect() =
        verifyUnavailableSourceRecovery(Availability.DISCONNECTED)

    fun testLostPermissionRetainsIdentityAndPlaylistsAcrossRestartAndRegrant() =
        verifyUnavailableSourceRecovery(Availability.ACCESS_LOST)

    private fun verifyUnavailableSourceRecovery(expected: Availability) {
        val original = repository.state.value.records.single()
        runBlocking { repository.editPlaylists { it.add(FAVORITES, original.id, 10).create("Storage recovery") } }
        val playlist = repository.state.value.playlists.custom.single().id
        runBlocking { repository.editPlaylists { it.add(playlist, original.id, 11) } }
        access.fail = expected == Availability.DISCONNECTED
        access.accessLost = expected == Availability.ACCESS_LOST
        refresh()
        assertEquals(expected, repository.state.value.records.single().availability)
        runBlocking { repository.removeMissing(setOf(original.id)) }
        assertEquals(original.id, repository.state.value.records.single().id)
        runBlocking { repository.close() }
        repository = LocalLibrary(context, access)
        // Cached readiness can precede the startup scan; finish that scan before
        // simulating a regrant, otherwise its failure can race the recovery pass.
        awaitIdle { it.records.singleOrNull()?.availability == expected && repository.completedScan.value != null }
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        assertTrue(repository.state.value.playlists.contains(playlist, original.id))
        access.fail = false
        access.accessLost = false
        refresh()
        val returned = repository.state.value.records.single()
        assertEquals(Availability.AVAILABLE, returned.availability)
        assertEquals(original.id, returned.id)
        assertEquals(original.importedAt, returned.importedAt)
        assertEquals(original.track, returned.track)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        assertTrue(repository.state.value.playlists.contains(playlist, original.id))
    }

    fun testCancellationRetainsCompletedImportsAndDirtyRequestGetsFollowup() {
        access.file = "slow"
        access.slow = true
        access.started = false
        repository.refresh()
        runBlocking { withTimeout(5000) { while (!access.started) delay(10) } }
        repository.cancel()
        awaitIdle { it.summary.incomplete }
        assertEquals(Availability.AVAILABLE, repository.state.value.records.single().availability)
        access.slow = false
        repository.refresh()
        awaitIdle { it.records.singleOrNull()?.location?.endsWith("slow") == true }
    }
    fun testOverlappingSourcesExclusionAndRemovalKeepOnlyCoveredMemberships() {
        val id = repository.state.value.records.single().id
        val prefs = context.getSharedPreferences("onboarding", 0)
        val other = "content://test.documents/tree/other"
        saveOnboarding(prefs, loadOnboarding(prefs).add(OnboardingFolder(other, "Other", "Test other")))
        repository.refresh()
        awaitIdle { it.records.singleOrNull()?.paths?.size == 2 }
        assertEquals(id, repository.state.value.records.single().id)
        assertEquals(1, access.reads)
        runBlocking { repository.editPlaylists { it.add(FAVORITES, id, 10) } }
        saveOnboarding(prefs, loadOnboarding(prefs).remove(source))
        repository.refresh()
        awaitIdle { it.records.singleOrNull()?.paths?.singleOrNull()?.source == other }
        assertTrue(repository.state.value.playlists.contains(FAVORITES, id))
        saveOnboarding(prefs, loadOnboarding(prefs).remove(other))
        repository.refresh()
        awaitIdle { it.records.isEmpty() }
        assertTrue(repository.state.value.playlists.favorites.isEmpty())
    }
    fun testMetadataReaderAcceptsUntaggedShortWaveWithFilenameFallback() = runBlocking {
        val file = File(context.cacheDir, "short.wav")
        val pcm = ByteArray(1600)
        val bytes = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        bytes.putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        bytes.put("data".toByteArray()).putInt(pcm.size).put(pcm)
        file.writeBytes(bytes.array())
        val (track, hash) = readAudio(context, AudioDocument(Uri.fromFile(file), "wave", file.name, "audio/wav", file.length(), file.lastModified()), "wave")
        assertEquals("short.wav", track.title)
        assertEquals("Unknown artist", track.artist)
        assertEquals("Unknown album", track.album)
        assertTrue(track.tags!!.artists.isEmpty())
        assertEquals("", hash)
        file.delete()
        Unit
    }
    fun testSourceScopedExclusionKeepsOverlappingGrantAndEmptyDirectories() {
        access.nested = true
        refresh()
        val id = repository.state.value.records.single().id
        val prefs = context.getSharedPreferences("onboarding", 0)
        val overlapping = "content://test.documents/tree/sub"
        saveOnboarding(prefs, loadOnboarding(prefs).add(OnboardingFolder(overlapping, "Sub", "Nested source")))
        repository.refresh()
        awaitIdle { it.records.singleOrNull()?.paths?.size == 2 }
        val excluded = "content://test.documents/tree/music/document/sub"
        saveOnboarding(prefs, loadOnboarding(prefs).copy(exclusions = setOf(excluded)))
        repository.refresh()
        awaitIdle { it.records.singleOrNull()?.paths?.singleOrNull()?.source == overlapping }
        assertEquals(id, repository.state.value.records.single().id)
        val empty = "content://test.documents/tree/music/document/empty"
        assertNotNull(repository.state.value.folders.get(empty))
        assertTrue(repository.state.value.folders.contents(empty).isEmpty())
    }
    fun testFolderFilterPersistsThroughRestartAndReconnectAndResetsWithMainSource() {
        access.nested = true
        refresh()
        val id = repository.state.value.records.single().id
        val branch = repository.state.value.records.single().paths.single().directories
        val prefs = context.getSharedPreferences("onboarding", 0)
        val filter = FolderFilter(source, true).checkBranch(branch, false)
        runBlocking {
            repository.editPlaylists { it.add(FAVORITES, id, 1L) }
            repository.applyFolderFilter(filter)
        }
        val version = repository.state.value.version
        assertTrue(repository.state.value.tracks.isEmpty())
        assertNotNull(repository.state.value.filterFolders.find { it.entry.id == branch.last() })
        assertNull(repository.state.value.folders.get(branch.last()))
        assertEquals(listOf(id), repository.state.value.playlists.trackIds(FAVORITES))
        assertEquals(version, repository.state.value.version)

        access.fail = true
        refresh()
        assertEquals(filter, repository.state.value.folderFilter)
        runBlocking { repository.close() }
        access.fail = false
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.availability == Availability.AVAILABLE && repository.completedScan.value != null }
        assertEquals(filter, repository.state.value.folderFilter)
        assertTrue(repository.state.value.tracks.isEmpty())
        runBlocking { repository.applyFolderFilter(filter.copy(enabled = false)) }
        assertEquals(listOf(id), repository.state.value.tracks.map { it.id })

        val other = "content://test.documents/tree/other"
        saveOnboarding(prefs, loadOnboarding(prefs).add(OnboardingFolder(source, "Music", "Regranted")).apply {
            assertEquals(source, folders.first().uri)
        }.remove(source).add(OnboardingFolder(other, "Other", "New source")))
        repository.refresh()
        awaitIdle { it.folderFilter.source == other }
        assertEquals(FolderFilter(other), repository.state.value.folderFilter)
    }

    fun testCleanupRechecksFileReturnedAfterPreview() {
        val id = repository.state.value.records.single().id
        access.file = null
        refresh()
        assertEquals(Availability.MISSING, repository.state.value.records.single().availability)
        access.file = "song"
        runBlocking { repository.removeMissing(setOf(id)) }
        assertEquals(id, repository.state.value.records.single().id)
        refresh()
        assertEquals(Availability.AVAILABLE, repository.state.value.records.single().availability)
    }
    fun testChangeDuringScanQueuesFollowupWithoutLosingDirtyState() {
        access.file = "during"
        access.started = false
        access.slow = true
        repository.refresh()
        runBlocking { withTimeout(5000) { while (!access.started) delay(10) } }
        access.file = "after"
        repository.refresh(source)
        access.slow = false
        awaitIdle { it.records.singleOrNull()?.filename == "after.wav" }
        assertTrue(access.reads >= 3)
    }
    fun testResetInvalidatesSlowWorkAndPreservesEmptyCustomPlaylists() {
        runBlocking { repository.editPlaylists { it.create("Road trip").add(FAVORITES, repository.state.value.records.single().id, 10) } }
        access.file = "slow"
        access.slow = true
        access.started = false
        repository.refresh()
        runBlocking { withTimeout(5000) { while (!access.started) delay(10) } }
        val prefs = context.getSharedPreferences("onboarding", 0)
        saveOnboarding(prefs, loadOnboarding(prefs).copy(folders = emptyList(), resetPending = true))
        runBlocking { repository.reset() }
        access.slow = false
        saveOnboarding(prefs, loadOnboarding(prefs).copy(resetPending = false))
        repository.refresh()
        awaitIdle { it.records.isEmpty() }
        assertEquals("Road trip", repository.state.value.playlists.custom.single().name)
        assertTrue(repository.state.value.playlists.custom.single().tracks.isEmpty())
        assertTrue(repository.state.value.playlists.favorites.isEmpty())
        runBlocking { repository.close() }
        repository = LocalLibrary(context, access)
        awaitIdle { it.playlists.custom.size == 1 }
        assertTrue(repository.state.value.records.isEmpty())
    }
    fun testAlbumYearUsesReleaseTagInsteadOfContainerCreationDate() = runBlocking {
        val file = File(context.cacheDir, "release-year.m4a")
        instrumentation.context.assets.open("release-year.m4a").use { input -> file.outputStream().use { input.copyTo(it) } }
        val (track, _) = readAudio(context, AudioDocument(Uri.fromFile(file), "release-year", file.name, "audio/mp4", file.length(), file.lastModified()), "year")
        assertEquals("1985", track.year)
        assertEquals("1985", track.tags!!.releaseDate)
        file.delete()
        Unit
    }
    fun testFullDateTagBecomesYearAndAbsentReleaseTagsStayEmpty() = runBlocking {
        for ((asset, expected) in listOf("full-release-date.flac" to "2004", "no-release-year.m4a" to null)) {
            val file = File(context.cacheDir, asset)
            try {
                instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
                val (track, _) = readAudio(context, AudioDocument(Uri.fromFile(file), asset, asset,
                    if (asset.endsWith("flac")) "audio/flac" else "audio/mp4", file.length(), file.lastModified()), asset)
                assertEquals(asset, expected, track.year)
            } finally { file.delete() }
        }
        Unit
    }
    fun testMetadataReaderUpdateRefreshesCachedTracksWithoutChangingIdentity() {
        val original = repository.state.value.records.single()
        runBlocking { repository.editPlaylists { it.add(FAVORITES, original.id, 10) } }
        val reads = access.reads
        runBlocking { repository.close() }
        context.getSharedPreferences("library-metadata", 0).edit().putInt("readerVersion", 2).commit()
        access.year = "2007"
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.track?.year == "2007" && access.reads > reads }
        assertEquals(original.id, repository.state.value.records.single().id)
        assertEquals(original.importedAt, repository.state.value.records.single().importedAt)
        assertTrue(repository.state.value.playlists.contains(FAVORITES, original.id))
        assertEquals(METADATA_READER_VERSION, context.getSharedPreferences("library-metadata", 0).getInt("readerVersion", 0))
        val updatedReads = access.reads
        refresh()
        assertEquals(updatedReads, access.reads)
    }
    fun testId3DatesReachBothPlayerYearAndTrackInfo() = runBlocking {
        for ((asset, date) in listOf(
            "id3-recording-release.mp3" to "2007",
            "id3-conflicting-dates.mp3" to "2007",
            "id3-release-only.mp3" to "2007-08-21",
            "id3-no-date.mp3" to null
        )) {
            val file = File(context.cacheDir, asset)
            try {
                instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
                val before = file.readBytes()
                val (track, fingerprint) = readAudio(context, AudioDocument(Uri.fromFile(file), asset, asset,
                    "audio/mpeg", file.length(), file.lastModified()), asset)
                assertEquals(asset, date?.take(4), track.year)
                assertEquals(asset, date, track.tags!!.releaseDate)
                assertEquals(asset, date?.take(4), track.tags.fields().toMap()["Year"])
                assertEquals(asset, date?.take(4), releaseYear(track.year, track.tags.releaseDate))
                assertEquals("Metadata import must not hash audio payloads", "", fingerprint)
                assertTrue(before.contentEquals(file.readBytes()))
            } finally { file.delete() }
        }
        Unit
    }
    fun testMetadataRefreshStaysPendingAcrossUnavailableSourceAndRestart() {
        val original = repository.state.value.records.single()
        runBlocking { repository.close() }
        val prefs = context.getSharedPreferences("library-metadata", 0)
        prefs.edit().putInt("readerVersion", 2).commit()
        access.fail = true
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.availability == Availability.DISCONNECTED }
        assertEquals(2, prefs.getInt("readerVersion", 0))
        runBlocking { repository.close() }
        access.fail = false
        access.year = "2007"
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.track?.year == "2007" }
        assertEquals(original.id, repository.state.value.records.single().id)
        assertEquals(original.importedAt, repository.state.value.records.single().importedAt)
        assertEquals(METADATA_READER_VERSION, prefs.getInt("readerVersion", 0))
    }
    fun testCancelledMetadataRefreshRetriesAfterRestart() {
        val original = repository.state.value.records.single()
        runBlocking { repository.close() }
        val prefs = context.getSharedPreferences("library-metadata", 0)
        prefs.edit().putInt("readerVersion", 2).commit()
        access.slow = true
        access.started = false
        repository = LocalLibrary(context, access)
        runBlocking { withTimeout(5000) { while (!access.started) delay(10) } }
        runBlocking { repository.close() }
        assertEquals(2, prefs.getInt("readerVersion", 0))
        access.slow = false
        access.year = "2007"
        repository = LocalLibrary(context, access)
        awaitIdle { it.records.singleOrNull()?.track?.year == "2007" }
        assertEquals(original.id, repository.state.value.records.single().id)
        assertEquals(METADATA_READER_VERSION, prefs.getInt("readerVersion", 0))
    }
    private class TestPlaylistFiles : PortablePlaylistAccess {
        @Volatile var contents: ByteArray? = "song.wav\nextra-0.wav\n".toByteArray()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        var onRead: () -> Unit = {}
        var onWrite: () -> Unit = {}
        var onExport: (ByteArray) -> Unit = { error("Unexpected export") }
        override fun hasWriteGrant(source: String) = true
        override fun read(uri: Uri): ByteArray {
            reads.incrementAndGet()
            val bytes = checkNotNull(contents)
            onRead()
            return bytes
        }
        override fun export(uri: Uri, bytes: ByteArray) = onExport(bytes)
        override fun delete(uri: Uri) { contents = null }
        override suspend fun write(uri: Uri, expected: ByteArray, bytes: ByteArray, beforeWrite: suspend () -> Unit) {
            check(expected.contentEquals(contents))
            beforeWrite()
            onWrite()
            check(expected.contentEquals(contents))
            contents = bytes
        }
    }

    private fun installPlaylist(): TestPlaylistFiles {
        runBlocking { repository.close() }
        val files = TestPlaylistFiles()
        access.playlists = { if (files.contents == null) emptyList() else listOf("Road.m3u") }
        access.playlistSize = files.contents!!.size.toLong()
        repository = LocalLibrary(context, access, files)
        awaitIdle { repository.completedScan.value != null && it.portablePlaylists.size == 1 }
        return files
    }

    fun testExportRejectsUnreadPlaylistAndAllowsPreviouslyReadEmptyFile() {
        runBlocking { repository.close() }
        val files = TestPlaylistFiles().apply { contents = null }
        access.playlists = { listOf("Road.m3u") }
        val destination = Uri.parse("content://test.files/path/road-export.m3u8")
        fun reopen() {
            repository = LocalLibrary(context, access, files)
            awaitIdle { repository.completedScan.value != null && it.portablePlaylists.size == 1 }
        }

        reopen()
        repeat(2) {
            val unread = repository.state.value.portablePlaylists.single()
            assertFalse(unread.canExport)
            val failure = runBlocking { runCatching { repository.exportPlaylist(unread.id, destination) } }
            assertEquals("The playlist must be read before it can be exported.", failure.exceptionOrNull()?.message)
            runBlocking { repository.close() }
            reopen()
        }

        files.contents = byteArrayOf()
        refresh()
        assertTrue(repository.state.value.portablePlaylists.single().available)
        files.contents = null
        runBlocking { repository.close() }
        reopen()
        val cached = repository.state.value.portablePlaylists.single()
        assertFalse(cached.available)
        assertTrue(cached.canExport)
        var exported: ByteArray? = null
        files.onExport = { exported = it }
        runBlocking { repository.exportPlaylist(cached.id, destination) }
        assertEquals(0, exported?.size)
    }

    fun testPodcastCoverageReusesMusicScanAndPlaylistUntilOverlapChanges() = runBlocking {
        repository.close()
        val prefs = context.getSharedPreferences(PODCAST_DIRECTORY_PREFS, 0)
        val tree = "content://test.documents/tree/podcasts"
        val files = TestPlaylistFiles()
        access.playlists = { listOf("Road.m3u") }
        access.playlistSize = files.contents!!.size.toLong()
        var locations = setOf("test.documents:episode")
        try {
            saveOnboarding(prefs, OnboardingState(completed = true,
                folders = listOf(OnboardingFolder(tree, "Podcasts", "Test"))))
            repository = LocalLibrary(context, access, files, podcastLocations = { locations })
            awaitIdle { repository.completedScan.value != null }
            val song = repository.state.value.tracks.single().id
            val startup = repository.state.value.summary.passId
            val reads = files.reads.get()
            assertEquals(1, reads)

            // A fresh set with the same contents is normal after the podcast scan finishes.
            locations = hashSetOf("test.documents:episode")
            repository.refreshPodcastSeparation().join()
            repository.refresh(trigger = ScanTrigger.FOREGROUND)
            awaitIdle { it.summary.passId > startup }
            assertEquals(startup + 1, repository.state.value.summary.passId)
            assertTrue(repository.state.value.summary.diagnostics.contains("triggers=FOREGROUND "))
            assertEquals(reads, files.reads.get())

            locations = locations + "test.documents:song"
            repository.refreshPodcastSeparation().join()
            awaitIdle { it.summary.passId > startup + 1 }
            assertTrue(repository.state.value.tracks.isEmpty())
            assertNull(repository.state.value.portablePlaylists.single().trackIds.first())
            val excluded = repository.state.value.summary.passId
            val excludedReads = files.reads.get()
            repository.refresh(trigger = ScanTrigger.FOREGROUND)
            awaitIdle { it.summary.passId > excluded }
            assertEquals(excludedReads, files.reads.get())

            locations = emptySet()
            repository.refreshPodcastSeparation().join()
            awaitIdle { it.summary.passId > excluded + 1 }
            assertEquals(song, repository.state.value.portablePlaylists.single().trackIds.first())
        } finally {
            prefs.edit().clear().commit()
        }
    }

    fun testPlaylistRefreshUsesVerifiedMetadataAndRechecksManualAndChangedTrackInputs() {
        val files = installPlaylist()
        val song = repository.state.value.tracks.single().id
        fun foreground() {
            val pass = repository.state.value.summary.passId
            repository.refresh(trigger = ScanTrigger.FOREGROUND)
            awaitIdle { it.summary.passId > pass }
        }
        val reads = files.reads.get()
        foreground()
        assertEquals(reads, files.reads.get())
        assertEquals(listOf(song, null), repository.state.value.portablePlaylists.single().trackIds)
        access.extraFiles = 1
        foreground()
        val extra = repository.state.value.records.single { it.filename == "extra-0.wav" }.id
        assertEquals(listOf(song, extra), repository.state.value.portablePlaylists.single().trackIds)
        files.contents = "extra-0.wav\nsong.wav\n".toByteArray()
        refresh()
        assertEquals(listOf(extra, song), repository.state.value.portablePlaylists.single().trackIds)
        val current = repository.state.value.portablePlaylists.single()
        refresh()
        assertSame(current, repository.state.value.portablePlaylists.single())
        access.playlistModified = 0
        val before = files.reads.get()
        foreground()
        foreground()
        assertEquals(before + 2, files.reads.get())
    }

    fun testSlowPlaylistReadAllowsEditsAndCannotOverwriteNewerMembership() {
        val files = installPlaylist()
        val first = repository.state.value.portablePlaylists.single()
        val song = repository.state.value.tracks.single().id
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        files.onRead = {
            files.onRead = {}
            entered.countDown()
            check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
        }
        val queries = access.queries
        repository.refresh()
        try {
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            runBlocking {
                withTimeout(3000) {
                    repository.editPlaylists { it.add(FAVORITES, song, 10) }
                    repository.editPortablePlaylist(PortablePlaylistEdit.Remove(first, 1))
                }
            }
            assertEquals("song.wav\n", files.contents!!.toString(Charsets.UTF_8))
        } finally {
            release.countDown()
        }
        awaitIdle()
        assertTrue(repository.state.value.playlists.contains(FAVORITES, song))
        assertEquals(listOf(song), repository.state.value.portablePlaylists.single().trackIds)
        assertEquals(queries + 1, access.queries)
    }

    fun testDeleteDuringPlaylistReadCannotResurrectFileOrDiscardOtherDiscoveries() {
        val files = installPlaylist()
        val road = repository.state.value.portablePlaylists.single()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        // Both files have identical contents. Read the new file first, then pause
        // with a stale copy of Road while the user deletes it.
        access.playlists = { listOf("New.m3u", "Road.m3u") }
        val initialReads = files.reads.get()
        files.onRead = {
            if (files.reads.get() == initialReads + 2) {
                entered.countDown()
                check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        repository.refresh()
        try {
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            runBlocking { withTimeout(3000) { repository.editPortablePlaylist(PortablePlaylistEdit.Delete(road)) } }
        } finally {
            release.countDown()
        }
        awaitIdle()
        assertEquals(listOf("New.m3u"), repository.state.value.portablePlaylists.map { it.filename })
        assertEquals(road.trackIds, repository.state.value.portablePlaylists.single().trackIds)
    }

    fun testLegacyPlaylistEditResolvesPathsWhenSavedBytesBecomeUtf8() {
        val original = "café.wav\nÃ©.wav\n".toByteArray(charset("windows-1252"))
        assertEditedPlaylistResolvesOutput(original, "é.wav\n".toByteArray())
    }

    fun testPlaylistEditResolvesPathsWhenSecondLineBecomesUtf8Bom() {
        val original = "missing.wav\n\uFEFFé.wav\n".toByteArray()
        assertEditedPlaylistResolvesOutput(original, "\uFEFFé.wav\n".toByteArray())
    }

    private fun assertEditedPlaylistResolvesOutput(original: ByteArray, expected: ByteArray) {
        runBlocking { repository.close() }
        val files = TestPlaylistFiles().apply { contents = original }
        access.file = "é"
        access.playlists = { listOf("Road.m3u") }
        access.playlistSize = original.size.toLong()
        repository = LocalLibrary(context, access, files)
        awaitIdle { repository.completedScan.value != null && it.portablePlaylists.size == 1 }
        val audio = repository.state.value.records.single { it.filename == "é.wav" }.id
        val playlist = repository.state.value.portablePlaylists.single()
        assertEquals(listOf(null, null), playlist.trackIds)

        runBlocking { repository.editPortablePlaylist(PortablePlaylistEdit.Remove(playlist, 0)) }

        assertTrue(expected.contentEquals(files.contents))
        assertEquals(listOf(audio), repository.state.value.portablePlaylists.single().trackIds)
        refresh()
        assertEquals(listOf(audio), repository.state.value.portablePlaylists.single().trackIds)
    }

    fun testVerifiedFileEditsAvoidTraversalAndAllowConcurrentLocalWrites() {
        val files = installPlaylist()
        val queries = access.queries
        val song = repository.state.value.tracks.single().id
        fun road() = repository.state.value.portablePlaylists.single()
        val original = road()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        files.onWrite = {
            entered.countDown()
            check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
        }
        runBlocking {
            val edit = async(Dispatchers.IO) { repository.editPortablePlaylist(PortablePlaylistEdit.Add(original, song)) }
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                withTimeout(3000) { repository.editPlaylists { it.create("During write") } }
            } finally {
                release.countDown()
            }
            edit.await()
            assertTrue(runCatching { repository.editPortablePlaylist(PortablePlaylistEdit.Remove(original, 0)) }.isFailure)
            repository.editPortablePlaylist(PortablePlaylistEdit.Move(road(), 1, 0))
            assertEquals(listOf(null, song, song), road().trackIds)
            repository.editPortablePlaylist(PortablePlaylistEdit.Remove(road(), 1))
            assertEquals(listOf(null, song), road().trackIds)
            repository.editPortablePlaylist(PortablePlaylistEdit.Delete(road()))
        }
        assertTrue(repository.state.value.portablePlaylists.isEmpty())
        assertEquals("During write", repository.state.value.playlists.custom.single().name)
        // A queued source refresh would traverse the root before this explicit pass.
        refresh()
        assertEquals(queries + 1, access.queries)
    }

    fun testResetDuringBlockedPlaylistReadDiscardsStaleResult() {
        val files = installPlaylist()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        files.onRead = {
            entered.countDown()
            check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
        }
        repository.refresh()
        try {
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            runBlocking { withTimeout(3000) { repository.reset() } }
        } finally {
            release.countDown()
        }
        runBlocking { repository.close() }
        withLibraryDatabase { db -> assertTrue(db.portablePlaylists().isEmpty()) }
        assertTrue(repository.state.value.records.isEmpty())
        assertTrue(repository.state.value.portablePlaylists.isEmpty())
        repository = LocalLibrary(context, access)
    }

    fun testPortablePlaylistRoundTripWithDuplicatesMissingTracksAndInterruptedWrites() {
        val drive = File(context.filesDir, "portable-playlists").apply { mkdirs() }
        val files = PortablePlaylistFiles(context)
        val pc = File(drive, "Road.m3u")
        val created = File(drive, "Car.m3u8")
        val musicFile = File(drive, "song.wav").apply { writeText("untouched") }
        fun disk(uri: Uri) = File(drive, DocumentsContract.getDocumentId(uri))
        var writable = false
        var interrupt = false
        val provider = object : PortablePlaylistAccess {
            override fun hasWriteGrant(source: String) = writable
            override fun read(uri: Uri) = files.read(Uri.fromFile(disk(uri)))
            override fun export(uri: Uri, bytes: ByteArray) {
                if (interrupt) error("Simulated export failure")
                val file = uri.playlistDocumentId()?.let { disk(uri) } ?: File(drive, uri.lastPathSegment!!)
                files.export(Uri.fromFile(file), bytes)
            }
            override fun delete(uri: Uri) { check(disk(uri).delete()) }
            override suspend fun write(uri: Uri, expected: ByteArray, bytes: ByteArray, beforeWrite: suspend () -> Unit) {
                if (interrupt) {
                    beforeWrite()
                    disk(uri).writeBytes(bytes.copyOf(10))
                    error("Simulated drive removal during write")
                }
                files.write(Uri.fromFile(disk(uri)), expected, bytes, beforeWrite)
            }
        }
        fun edit(edit: PortablePlaylistEdit) = runBlocking { repository.editPortablePlaylist(edit) }
        fun reject(request: PortablePlaylistEdit, message: String) {
            val error = runCatching { edit(request) }.exceptionOrNull()
            assertTrue("$message (actual: $error)", error?.message?.contains(message) == true)
        }
        val raw = "#EXTM3U\r\nsong.wav\r\nmissing.wav\r\n#EXTINF:1,Repeat\r\nsong.wav\r\n"
        pc.writeText(raw)
        access.playlists = { drive.listFiles().orEmpty().filter { isPlaylistFile(it.name) }.map { it.name } }
        runBlocking { repository.close() }
        val prefs = context.getSharedPreferences("onboarding", 0)
        saveOnboarding(prefs, loadOnboarding(prefs).add(OnboardingFolder(source, "Music", "Internal storage - Music")))
        repository = LocalLibrary(context, access, provider)
        awaitIdle { it.portablePlaylists.size == 1 }
        fun road() = repository.state.value.portablePlaylists.single { it.filename == pc.name }
        val original = road()
        val song = repository.state.value.tracks.single().id
        assertEquals(listOf(song, null, song), original.trackIds)
        reject(PortablePlaylistEdit.Remove(original, 0), "Write access")
        assertEquals(raw, pc.readText())

        writable = true
        access.extraFiles = 1
        val pcEdit = "#EXTM3U\r\nextra-0.wav\r\nsong.wav\r\nmissing.wav\r\n#EXTINF:1,Repeat\r\nsong.wav\r\n"
        pc.writeText(pcEdit)
        reject(PortablePlaylistEdit.Remove(original, 0), "changed in storage")
        assertEquals(pcEdit, pc.readText())
        refresh()
        assertEquals(original.id, road().id)
        val extra = repository.state.value.records.single { it.filename == "extra-0.wav" }.id
        assertEquals(listOf(extra, song, null, song), road().trackIds)
        edit(PortablePlaylistEdit.Remove(road(), 1))
        assertEquals(listOf("extra-0.wav", "missing.wav", "song.wav"), runBlocking { repository.playlistPaths(road()) })
        assertTrue(pc.readText().contains("#EXTINF:1,Repeat\r\nsong.wav"))
        edit(PortablePlaylistEdit.Move(road(), 2, 0))
        edit(PortablePlaylistEdit.Add(road(), song))
        assertEquals(listOf(song, extra, null, song), road().trackIds)

        val stable = pc.readText()
        interrupt = true
        reject(PortablePlaylistEdit.Remove(road(), 0), "Simulated drive removal")
        awaitIdle { road().interruptedWrite }
        assertEquals(listOf(song, extra, null, song), road().trackIds)
        runBlocking { repository.close() }
        repository = LocalLibrary(context, access, provider)
        awaitIdle { it.portablePlaylists.size == 1 && repository.completedScan.value != null }
        assertTrue(road().interruptedWrite)
        interrupt = false
        edit(PortablePlaylistEdit.Restore(road()))
        assertEquals(stable, pc.readText())

        runBlocking {
            repository.editPlaylists { it.create("Car").add(FAVORITES, song, 1) }
            repository.editPlaylists { it.add(it.custom.single().id, song, 2) }
        }
        val customId = repository.state.value.playlists.custom.single().id
        fun export(id: String, name: String) = runBlocking {
            repository.exportPlaylist(id, DocumentsContract.buildDocumentUri("test.documents", name))
        }
        writable = false // The new document's picker grant is independent of tree write access.
        export(customId, created.name)
        assertEquals("song.wav\n", created.readText())
        refresh()
        val copy = repository.state.value.portablePlaylists.single { it.filename == created.name }
        assertEquals("Car", copy.name)
        assertEquals(listOf(song), copy.trackIds)
        assertEquals("Car", repository.state.value.playlists.custom.single().name)
        export(FAVORITES, "favorites.export")
        assertEquals("song.wav\n", File(drive, "favorites.export").readText())
        runBlocking {
            repository.exportPlaylist(FAVORITES, Uri.parse("content://test.files/path/favorites-opaque.export"))
        }
        assertEquals("song.wav\n", File(drive, "favorites-opaque.export").readText())
        export(road().id, "road.export")
        assertEquals("song.wav\nextra-0.wav\nmissing.wav\nsong.wav\n", File(drive, "road.export").readText())
        interrupt = true
        assertTrue(runCatching { export(road().id, "failed.m3u8") }.isFailure)
        interrupt = false
        assertEquals(stable, pc.readText())
        assertTrue(runCatching { export(road().id, pc.name) }.isFailure)
        assertEquals(stable, pc.readText())
        assertTrue(runCatching { export(RECENT_PLAYED, "recent.m3u8") }.isFailure)
        writable = true
        edit(PortablePlaylistEdit.Remove(copy, 0))
        assertEquals("", created.readText())
        assertEquals(listOf(song), repository.state.value.playlists.trackIds(customId))
        access.fail = true
        refresh()
        assertFalse(road().available)
        assertEquals(listOf(song, extra, null, song), road().trackIds)
        access.fail = false
        access.accessLost = true
        refresh()
        assertFalse(road().available)
        access.accessLost = false
        refresh()
        assertTrue(road().available)
        access.loading = true
        assertTrue(pc.delete())
        refresh()
        assertFalse(road().available)
        access.loading = false
        refresh()
        assertEquals(listOf(created.name), repository.state.value.portablePlaylists.map { it.filename })
        edit(PortablePlaylistEdit.Delete(repository.state.value.portablePlaylists.single()))
        assertFalse(created.exists())
        assertEquals("untouched", musicFile.readText())

        export(customId, created.name)
        saveOnboarding(prefs, loadOnboarding(prefs).copy(folders = emptyList(), resetPending = true))
        runBlocking { repository.reset() }
        assertTrue(repository.state.value.portablePlaylists.isEmpty())
        assertTrue(created.exists())
        assertTrue(musicFile.exists())
    }

    fun testPlaylistExportRecognizesInternalStoragePickerDestinations() {
        val externalStorage = "com.android.externalstorage.documents"
        val downloads = "com.android.providers.downloads.documents"
        fun destination(authority: String, id: String): PlaylistRoot? {
            val uri = DocumentsContract.buildDocumentUri(authority, id)
            return playlistDestination(context.contentResolver, uri, uri.playlistDocumentId())
        }
        val volume = "$externalStorage:primary"
        val primary = android.os.Environment.getExternalStorageDirectory().absolutePath
        assertEquals(PlaylistRoot(volume, listOf("Download")), destination(downloads, "1"))
        assertEquals(PlaylistRoot(volume, listOf("Download", "Trips")),
            destination(downloads, "raw:$primary/Download/Trips/Set.m3u8"))
        assertEquals(PlaylistRoot(volume, listOf("Documents", "Trips")),
            destination(externalStorage, "home:Trips/Set.m3u8"))
        assertNull(destination(downloads, "raw:$primary/../other/Set.m3u8"))
        assertNull(destination("test.documents", "1"))
    }

    private fun withLibraryDatabase(block: (LibraryDatabase) -> Unit) {
        val db = LibraryDatabase(context)
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    fun testSchemaTwoMigratesPortableDocumentAndInterruptedWriteTogether() {
        val track = repository.state.value.records.single().id
        runBlocking { repository.close() }
        val document = PlaylistDocument(listOf(
            PlaylistBlock(listOf(PlaylistLine("#header", "\r\n"))),
            PlaylistBlock(listOf(PlaylistLine("song.wav", "\r\n")), "song.wav"),
            PlaylistBlock(listOf(PlaylistLine("missing.wav", "")), "missing.wav")
        ), "UTF-8", emptyList(), "\r\n")
        val old = PortablePlaylist(source, "uri", "file", "Road.m3u", LibraryPath(source, emptyList(), emptyList()),
            document, listOf(track, null), interruptedWrite = true)
        val raw = "#header\r\nsong.wav\r\nmissing.wav".toByteArray()
        val payload = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(payload).use { it.writeObject(old) }
        withLibraryDatabase { db ->
            db.beginPlaylistWrite(old.id, raw, raw, "song.wav".toByteArray())
            db.writableDatabase.apply {
                execSQL("DROP TABLE playlist_chunks")
                execSQL("DROP TABLE portable_playlists")
                execSQL("CREATE TABLE portable_playlists (id TEXT PRIMARY KEY, payload BLOB NOT NULL)")
                execSQL("INSERT INTO portable_playlists VALUES (?,?)", arrayOf(old.id, payload.toByteArray()))
                version = 2
            }
        }
        repeat(2) {
            withLibraryDatabase { db ->
                val restored = db.portablePlaylists().single()
                assertEquals(old.id, restored.id)
                assertEquals(old.trackIds, restored.trackIds)
                assertTrue(restored.interruptedWrite)
                assertTrue(raw.contentEquals(db.playlistBytes(restored)))
                assertTrue(db.playlistWrite(old.id)!!.isInterrupted("song".toByteArray()))
            }
        }
        repository = LocalLibrary(context, access)
    }

    fun testLargePlaylistCacheReadsMembershipIndependentlyOfFileChunks() {
        val track = repository.state.value.records.single().id
        runBlocking { repository.close() }
        val bytes = "a.mp3\n".repeat(1_000_000).toByteArray()
        val root = PlaylistRoot("music", emptyList())
        val index = PlaylistPaths(listOf(PlaylistTrackPath(root, listOf("a.mp3"), track)))
        val ids = index.membership(PlaylistDocument.parse(bytes, "road.m3u8"), root, emptyList())
        val id = portablePlaylistId("file")
        withLibraryDatabase { db ->
            val revision = playlistRevision(bytes)
            db.stageDocument(id, revision, bytes)
            val item = IndexedPlaylist(source, "uri", "file", "road.m3u8",
                LibraryPath(source, emptyList(), emptyList()), revision, ids)
            db.commit(emptyList(), emptyList(), db.playlists()!!, portableAfter = listOf(item))
            // A newer scan dying before commit must leave the previous revision intact.
            db.stageDocument(id, playlistRevision("changed".toByteArray()), "changed".toByteArray())
        }
        withLibraryDatabase { db ->
            val restored = db.portablePlaylists().single()
            assertEquals(1_000_000, restored.trackIds.size)
            assertEquals(999_999, restored.trackIds.lastIndexOf(track))
            assertTrue(bytes.contentEquals(db.playlistBytes(restored)))
            db.writableDatabase.delete("playlist_chunks", "revision<>''", null)
            assertEquals(restored, db.portablePlaylists().single())
        }
        repository = LocalLibrary(context, access)
    }

    fun testPortablePlaylistSchemaUpgradePreservesExistingTracksAndLocalPlaylists() {
        val before = repository.state.value
        runBlocking {
            repository.editPlaylists { it.create("Local").add(FAVORITES, before.records.single().id, 10) }
            repository.close()
        }
        val path = context.getDatabasePath("local-library.db").path
        android.database.sqlite.SQLiteDatabase.openDatabase(path, null, 0).use {
            it.execSQL("DROP TABLE playlist_chunks")
            it.execSQL("DROP TABLE portable_playlists")
            it.execSQL("DROP TABLE playlist_writes")
            it.version = 1
        }
        repository = LocalLibrary(context, access)
        awaitIdle { repository.completedScan.value != null }
        val after = repository.state.value
        assertEquals(before.records, after.records)
        assertEquals("Local", after.playlists.custom.single().name)
        assertTrue(after.playlists.contains(FAVORITES, before.records.single().id))
        assertTrue(after.portablePlaylists.isEmpty())
    }

    private class FakeDocuments : DocumentAccess {
        @Volatile var file: String? = "song"
        @Volatile var playlistSize = 100L
        @Volatile var playlistModified = 1L
        var playlists: () -> List<String> = { emptyList() }
        @Volatile var fail = false
        @Volatile var accessLost = false
        @Volatile var slow = false
        @Volatile var started = false
        private val readCounter = java.util.concurrent.atomic.AtomicInteger()
        val reads get() = readCounter.get()
        @Volatile var nested = false
        @Volatile var year: String? = null
        @Volatile var queries = 0
        @Volatile var extraFiles = 0
        @Volatile var emptyFolders = 0
        @Volatile var changedFile: String? = null
        @Volatile var blockFile: String? = null
        @Volatile var blocked = false
        @Volatile var loading = false
        @Volatile var duplicateContent = false
        @Volatile var fingerprints = true
        @Volatile var modified = 1L
        override fun children(tree: Uri, id: String): MatrixCursor {
            queries++
            if (accessLost) throw SecurityException("Simulated persisted grant loss")
            if (fail) error("Drive disconnected")
            return object : MatrixCursor(arrayOf("id", "name", "mime", "size", "modified")) {
                override fun getExtras() = android.os.Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, loading) }
            }.apply {
                if (id.startsWith("empty-")) return@apply
                if (id == "music") playlists().forEach { addRow(arrayOf<Any>(it, it, "audio/x-mpegurl", playlistSize, playlistModified)) }
                if (id == "music" || id == "other") {
                    repeat(emptyFolders) { addRow(arrayOf<Any>("empty-$it", "Empty $it", DocumentsContract.Document.MIME_TYPE_DIR, 0, 1)) }
                    repeat(extraFiles) {
                        val name = "extra-$it"
                        addRow(arrayOf<Any>(name, "$name.wav", "audio/wav", 100, if (name == changedFile) modified + 1 else modified))
                    }
                }
                if (nested && id == "music") {
                    addRow(arrayOf<Any>("sub", "Sub", DocumentsContract.Document.MIME_TYPE_DIR, 0, 1))
                    addRow(arrayOf<Any>("empty", "Empty", DocumentsContract.Document.MIME_TYPE_DIR, 0, 1))
                } else if (id != "empty") file?.let { addRow(arrayOf<Any>(it, "$it.wav", "audio/wav", 100, modified)) }
            }
        }
        override suspend fun audio(document: AudioDocument, id: String): Pair<TrackMenuEntry, String> {
            readCounter.incrementAndGet()
            started = true
            val blockedFrom = blockFile?.removePrefix("extra-")?.toIntOrNull()
            val extraIndex = document.name.removePrefix("extra-").removeSuffix(".wav").toIntOrNull()
            if (document.name == "$blockFile.wav" || (blockedFrom != null && extraIndex != null && extraIndex >= blockedFrom)) {
                blocked = true
                while (blockFile != null) delay(10)
            }
            while (slow) delay(10)
            return TrackMenuEntry(document.name, "Unknown artist", "Unknown album", year = year, id = id,
                tags = TrackTags(releaseDate = year)) to when {
                    !fingerprints -> ""
                    document.name.startsWith("extra-") && !duplicateContent -> "${document.name}:${document.modified}"
                    else -> "unique-content"
                }
        }
    }
}
