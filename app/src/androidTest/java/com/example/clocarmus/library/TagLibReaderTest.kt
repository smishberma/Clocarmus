@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package com.example.clocarmus.library

import android.content.ContextWrapper
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.test.InstrumentationTestCase
import kotlinx.coroutines.*
import java.io.File

class TagLibReaderTest : InstrumentationTestCase() {
    private lateinit var directory: File
    private lateinit var context: ContextWrapper
    override fun setUp() {
        super.setUp()
        directory = File(instrumentation.targetContext.cacheDir, "taglib-test").apply { deleteRecursively(); mkdirs() }
        context = object : ContextWrapper(instrumentation.targetContext) {
            override fun getFilesDir() = directory
        }
    }
    override fun tearDown() { directory.deleteRecursively(); super.tearDown() }
    private fun fixture(name: String): File = File(directory, name).apply {
        instrumentation.context.assets.open(name).use { input -> outputStream().use { input.copyTo(it) } }
    }
    private fun document(file: File) = AudioDocument(Uri.fromFile(file), file.name, file.name,
        "audio/${file.extension}", file.length(), file.lastModified())

    fun testInstalledReaderMatchesApkIdentity() = runBlocking {
        // Manifest identity is independent of Kotlin's potentially inlined BuildConfig.
        // The same test APK can also exercise a signed, non-debuggable release APK.
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        assertEquals(version, Class.forName("com.example.clocarmus.BuildConfig").getField("VERSION_NAME").get(null))
        assertEquals(version, com.example.clocarmus.BuildConfig.VERSION_NAME)
        val timings = ScanTimings()
        for (name in listOf("taglib-prototype.mp3", "taglib-prototype.flac", "native-aac.m4a", "native-opus.opus")) {
            val track = readAudio(context, document(fixture(name)), name, timings).first
            assertEquals("Café 日本 🎵", track.title)
        }
        assertEquals(4L, timings.nativeReads.get())
        assertEquals(0L, timings.platformReads.get())
        assertTrue(timings.report().startsWith("metadataReader=TagLib "))
        android.util.Log.i("TagLibReleaseCheck", "version=$version ${timings.report()}")
        Unit
    }

    fun testNativeMp3FlacAndId3v23MetadataArtworkAndReadOnlyAccess() = runBlocking {
        for (name in listOf("taglib-prototype.mp3", "taglib-prototype.flac", "taglib-prototype-v23.mp3")) {
            val file = fixture(name)
            val original = file.readBytes()
            val track = TagLibReader.read(context, document(file), "stable-id", ScanTimings())
            assertNotNull("Native reader must succeed, not silently fall back: $name", track)
            track!!
            assertEquals("stable-id", track.id)
            assertEquals("Café 日本 🎵", track.title)
            // ID3v2.3 serializes this fixture's multiple artists as one slash-delimited
            // value. Preserve that tag literally rather than splitting names like AC/DC.
            assertEquals(if (name.contains("v23")) "Artist α/Artist β" else "Artist α", track.artist)
            if (!name.contains("v23")) assertEquals(listOf("Artist α", "Artist β"), track.tags!!.artists)
            assertEquals("Native test", track.album)
            assertEquals("Album artist", track.albumArtist)
            assertEquals("2004", track.year)
            assertEquals(2, track.trackNumber)
            assertEquals(1, track.discNumber)
            assertEquals(3, track.durationSeconds)
            assertEquals("2/12", track.tags!!.trackNumber)
            assertEquals("Composer", track.tags.composer)
            assertEquals(if (name.contains("v23")) listOf("Rock/Jazz") else listOf("Rock", "Jazz"), track.genres)
            assertTrue(File(track.artworkPath!!).length() > 0)
            assertTrue(original.contentEquals(file.readBytes()))
            val platform = readPlatformAudio(context, document(file), "stable-id").first
            assertEquals(platform.durationSeconds, track.durationSeconds)
        }
    }

    fun testOffsetBoundedDescriptorPreservesPositionAndOwnership() = runBlocking {
        val audio = fixture("taglib-prototype.mp3").readBytes()
        val packed = File(directory, "packed.bin").apply { writeBytes(ByteArray(4096) + audio + ByteArray(8192)) }
        // Load the native library through the same owner used in production.
        assertNotNull(TagLibReader.read(context, document(fixture("taglib-prototype.flac")), "load", ScanTimings()))
        ParcelFileDescriptor.open(packed, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            android.system.Os.lseek(descriptor.fileDescriptor, 123, android.system.OsConstants.SEEK_SET)
            val result = NativeAudioMetadata()
            assertTrue(TagLibReader.readNative(descriptor.fd, 4096, audio.size.toLong(), "", result))
            assertEquals("Café 日本 🎵", result.first("TITLE"))
            assertEquals(3, result.durationSeconds)
            assertEquals(123L, android.system.Os.lseek(descriptor.fileDescriptor, 0, android.system.OsConstants.SEEK_CUR))
            assertTrue(descriptor.fileDescriptor.valid())
            assertFalse(TagLibReader.readNative(descriptor.fd, Long.MAX_VALUE, 10, "", NativeAudioMetadata()))
        }
    }

    fun testNativeReadsThroughSafDocumentUrisAndRealResolver() = runBlocking {
        val tree = DocumentsContract.buildTreeDocumentUri(TagLibTestDocumentsProvider.AUTHORITY, TagLibTestDocumentsProvider.ROOT)
        val access = AndroidDocumentAccess(context)
        val timings = ScanTimings()
        access.children(tree, TagLibTestDocumentsProvider.ROOT).use { cursor ->
            assertEquals(5, cursor.count)
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val document = AudioDocument(DocumentsContract.buildDocumentUriUsingTree(tree, id),
                    documentLocation(tree, id), cursor.getString(1), cursor.getString(2), cursor.getLong(3), cursor.getLong(4))
                assertNotNull(TagLibReader.read(context, document, id, timings))
                val track = access.audio(document, id, timings).first
                assertEquals("Café 日本 🎵", track.title)
                assertEquals("2004", track.year)
            }
        }
        assertEquals(5L, timings.nativeReads.get())
        assertEquals(0L, timings.platformReads.get())
    }

    fun testUnsupportedAndRejectedFilesUsePlatformFallback() = runBlocking {
        val tree = DocumentsContract.buildTreeDocumentUri(TagLibTestDocumentsProvider.AUTHORITY, TagLibTestDocumentsProvider.ROOT)
        val documentId = "opaque-amr"
        val amr = AudioDocument(DocumentsContract.buildDocumentUriUsingTree(tree, documentId),
            documentLocation(tree, documentId), "native-fallback.amr", "audio/amr", -1, 0)
        val timings = ScanTimings()
        val result = readAudio(context, amr, "amr", timings).first
        assertEquals(3, result.durationSeconds)
        assertEquals(1L, timings.platformReads.get())
        assertEquals(0L, timings.nativeReads.get())
        assertTrue(timings.report().contains("fallback_rejected=1"))
        val corrupt = File(directory, "broken.flac").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertNull(TagLibReader.read(context, document(corrupt), "broken", ScanTimings()))
        val pipe = ParcelFileDescriptor.createPipe()
        try { assertFalse(TagLibReader.readNative(pipe[0].fd, 0, -1, "", NativeAudioMetadata())) }
        finally { pipe.forEach { it.close() } }
        Unit
    }

    fun testAllCommonContainerFamiliesReadMetadataNativelyAndKeepFilesUnchanged() = runBlocking {
        val artworkFormats = setOf("native-aac.m4a", "native-alac.m4a", "native-adts.aac", "native-opus.opus",
            "native-vorbis.ogg", "native-oggflac.oga", "native-pcm.wav", "native-aiff.aiff", "native-wma.wma",
            "native-wavpack.wv", "native-trueaudio.tta")
        for (name in artworkFormats + setOf("native-speex.spx", "native-matroska.mka", "native-webm.webm")) {
            val file = fixture(name)
            val original = file.readBytes()
            val timings = ScanTimings()
            val track = readAudio(context, document(file), "format-$name", timings).first
            assertEquals("Native reader must handle $name", 1L, timings.nativeReads.get())
            assertEquals(name, 0L, timings.platformReads.get())
            assertEquals(name, "Café 日本 🎵", track.title)
            assertEquals(name, "Artist α", track.artist)
            assertEquals(name, "Native test", track.album)
            assertEquals(name, "2004", track.year)
            assertEquals(name, 3, track.durationSeconds)
            assertEquals("format-$name", track.id)
            if (name in artworkFormats) assertTrue("Artwork: $name", File(track.artworkPath!!).length() > 0)
            assertTrue("Read-only import: $name", original.contentEquals(file.readBytes()))
        }
        Unit
    }

    fun testContentDetectionHandlesMissingAndMisleadingSuffixes() = runBlocking {
        for ((asset, name) in listOf("native-aac.m4a" to "actually-m4a.mp3", "native-opus.opus" to "no-suffix",
            "native-adts.aac" to "aac-with-wrong-suffix.flac",
            "native-matroska.mka" to "embedded-flac.flac")) {
            val renamed = File(directory, name).apply { writeBytes(fixture(asset).readBytes()) }
            val timings = ScanTimings()
            assertEquals("Café 日本 🎵", readAudio(context, document(renamed), name, timings).first.title)
            assertEquals(name, 1L, timings.nativeReads.get())
            assertEquals(name, 0L, timings.platformReads.get())
        }
        Unit
    }

    fun testTrackerHintsAndVideoOnlyRejection() = runBlocking {
        val module = fixture("native-module.mod")
        val timings = ScanTimings()
        val track = readAudio(context, document(module), "module", timings).first
        assertEquals(1L, timings.nativeReads.get())
        assertEquals("Native test", track.title)
        assertEquals(0, track.durationSeconds) // TagLib does not estimate tracker duration.
        val video = fixture("native-video-only.mp4")
        assertNull(TagLibReader.read(context, document(video), "video", ScanTimings()))
        try {
            readAudio(context, document(video), "video")
            fail("Video-only container must not be imported as audio")
        } catch (_: IllegalStateException) { }
        Unit
    }

    fun testConcurrentReadsShareArtworkAndDoNotLeakDescriptors() = runBlocking {
        val file = fixture("taglib-prototype.mp3")
        assertNotNull(TagLibReader.read(context, document(file), "warmup", ScanTimings()))
        val before = File("/proc/self/fd").list()!!.size
        val tracks = (0 until 64).chunked(4).flatMap { batch ->
            batch.map { id -> async(Dispatchers.IO) {
                TagLibReader.read(context, document(file), "track-$id", ScanTimings())!!
            } }.awaitAll()
        }
        assertEquals(64, tracks.map { it.id }.toSet().size)
        assertEquals(1, tracks.map { it.artworkPath }.toSet().size)
        assertTrue("Native reads leaked descriptors", File("/proc/self/fd").list()!!.size <= before + 4)
    }

    fun testCompareNativeAndPlatformOnSameFixtures() = runBlocking {
        val files = listOf(fixture("taglib-prototype.mp3"), fixture("taglib-prototype.flac"))
        suspend fun measure(native: Boolean): Long {
            val start = android.os.SystemClock.elapsedRealtime()
            repeat(50) { batch ->
                (0 until 4).map { index -> async(Dispatchers.IO) {
                    val doc = document(files[index % 2])
                    val track = if (native) TagLibReader.read(context, doc, "$batch-$index", ScanTimings())
                        else readPlatformAudio(context, doc, "$batch-$index").first
                    assertNotNull(track)
                    assertEquals("2004", track!!.year)
                } }.awaitAll()
            }
            return android.os.SystemClock.elapsedRealtime() - start
        }
        // Alternate order to expose warm-cache/order effects, not a phone guarantee.
        val platform1 = measure(false)
        val native1 = measure(true)
        val native2 = measure(true)
        val platform2 = measure(false)
        android.util.Log.i("TagLibPerformance", "200 reads/round, local 3.2s MP3/FLAC with art: platform=$platform1,$platform2 ms native=$native1,$native2 ms")
        Unit
    }
}
