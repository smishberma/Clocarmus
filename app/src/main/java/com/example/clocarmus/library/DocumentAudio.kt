package com.example.clocarmus.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.example.clocarmus.ui.player.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlinx.coroutines.CancellationException

internal data class AudioDocument(val uri: Uri, val location: String, val name: String, val mime: String, val size: Long, val modified: Long)
// TagLib's built-in audio families/aliases, plus platform-only AMR/3GP. A provider
// audio/* MIME type also allows content detection without a recognized suffix.
internal val audioExtensions = setOf(
    "mp3", "mp2", "aac", "flac", "ogg", "oga", "opus", "spx", "mpc", "wv", "ape", "tta",
    "m4a", "m4r", "m4b", "m4p", "mp4", "3g2", "m4v", "wma", "asf", "aif", "aiff", "afc", "aifc", "wav",
    "mod", "module", "nst", "wow", "s3m", "it", "xm", "dsf", "dff", "dsdiff", "shn", "mka", "mkv", "webm",
    "amr", "3gp"
)
internal fun audioCandidate(name: String, mime: String) = mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in audioExtensions
internal fun documentLocation(uri: Uri, id: String) = "${uri.authority}:$id"

/** Read metadata and embedded artwork, never hash the entire audio stream.
 * An empty fingerprint explicitly means there is no content-based relocation evidence.
 * The persisted record keeps its legacy fingerprint field for backward decoding.
 */
internal suspend fun readAudio(context: Context, document: AudioDocument, id: String, timings: ScanTimings = ScanTimings()): Pair<TrackMenuEntry, String> {
    val native = TagLibReader.read(context, document, id, timings)
    if (native != null) {
        timings.nativeReads.incrementAndGet()
        return native to ""
    }
    timings.platformReads.incrementAndGet()
    return readPlatformAudio(context, document, id, timings)
}

internal suspend fun readPlatformAudio(context: Context, document: AudioDocument, id: String,
    timings: ScanTimings = ScanTimings()): Pair<TrackMenuEntry, String> {
    val coroutineContext = currentCoroutineContext()
    coroutineContext.ensureActive()
    val retriever = MediaMetadataRetriever()
    try {
        timings.measure(ScanStage.OPEN_AUDIO) {
            val asset = openAudioAsset(context, document.uri) ?: throw IOException("Audio file unavailable")
            asset.use {
                if (it.declaredLength < 0) retriever.setDataSource(it.fileDescriptor)
                else retriever.setDataSource(it.fileDescriptor, it.startOffset, it.declaredLength)
            }
        }
        coroutineContext.ensureActive()
        fun tag(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
        check(tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") { "No supported audio stream" }
        val artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)
        val album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM)
        val taggedYear = tag(MediaMetadataRetriever.METADATA_KEY_YEAR)
        // MP4 release-date metadata is exposed through YEAR. DATE in these containers
        // is their creation timestamp, which must not invent a missing release year.
        val mp4 = tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) in setOf("audio/mp4", "video/mp4") ||
            document.name.substringAfterLast('.').lowercase(java.util.Locale.ROOT) in setOf("m4a", "mp4", "3gp")
        val taggedDate = if (mp4) null else tag(MediaMetadataRetriever.METADATA_KEY_DATE)
        val platformYear = releaseYear(taggedYear, taggedDate)
        val fallbackDate = if (platformYear == null && !mp4) {
            try {
                timings.measure(ScanStage.DATE_FALLBACK) {
                    openAudioAsset(context, document.uri)?.use { asset ->
                        asset.createInputStream().use { stream ->
                            readId3Date(stream) { coroutineContext.ensureActive() }
                        }
                    }
                }
            } catch (_: IOException) { null }
            catch (_: SecurityException) { null }
        } else null
        val year = platformYear ?: releaseYear(null, fallbackDate)
        val date = fallbackDate ?: taggedYear?.takeIf { releaseYear(it, null) != null } ?: taggedDate
        val number = tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
        val artwork = timings.measure(ScanStage.ARTWORK) {
            try {
                coroutineContext.ensureActive()
                retriever.embeddedPicture?.let { cacheEmbeddedArtwork(context, it) { coroutineContext.ensureActive() } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
        coroutineContext.ensureActive()
        return TrackMenuEntry(
            title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: document.name,
            artist = artist ?: "Unknown artist", album = album ?: "Unknown album",
            year = year, id = id,
            albumArtist = tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
            discNumber = tag(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)?.substringBefore('/')?.toIntOrNull(),
            trackNumber = number?.substringBefore('/')?.toIntOrNull(),
            durationSeconds = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { (it / 1000).toInt() },
            genres = tag(MediaMetadataRetriever.METADATA_KEY_GENRE)?.let { listOf(it) }.orEmpty(),
            tags = TrackTags(artists = listOfNotNull(artist), album = album, releaseDate = date,
                trackNumber = number, composer = tag(MediaMetadataRetriever.METADATA_KEY_COMPOSER),
                unreadFields = setOf("Comment", "Description", "Copyright", "Publisher") +
                    if (number?.contains('/') == true) emptySet() else setOf("Total album tracks")), artworkPath = artwork
        ) to ""
    } finally { retriever.release() }
}

internal interface DocumentAccess {
    fun children(tree: Uri, id: String): android.database.Cursor
    suspend fun audio(document: AudioDocument, id: String): Pair<TrackMenuEntry, String>
    suspend fun audio(document: AudioDocument, id: String, timings: ScanTimings): Pair<TrackMenuEntry, String> = audio(document, id)
}
internal class AndroidDocumentAccess(private val context: Context) : DocumentAccess {
    override fun children(tree: Uri, id: String): android.database.Cursor =
        context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null) ?: error("Folder unavailable")
    override suspend fun audio(document: AudioDocument, id: String) = readAudio(context, document, id)
    override suspend fun audio(document: AudioDocument, id: String, timings: ScanTimings) = readAudio(context, document, id, timings)
}
