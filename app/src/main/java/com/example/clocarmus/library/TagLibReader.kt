package com.example.clocarmus.library

import android.content.Context
import com.example.clocarmus.ui.player.TrackMenuEntry
import com.example.clocarmus.ui.player.TrackTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.Locale

/** Transient JNI output; deliberately not part of the serialized library model. */
@androidx.annotation.Keep
internal class NativeAudioMetadata {
    val tags = mutableMapOf<String, MutableList<String>>()
    var durationSeconds: Int = 0
    var artwork: ByteArray? = null
    fun putTag(key: String, value: String) {
        value.trim().takeIf { it.isNotEmpty() }?.let { tags.getOrPut(key) { mutableListOf() }.add(it) }
    }
    fun first(key: String) = tags[key]?.firstOrNull()
}

@androidx.annotation.Keep
internal object TagLibReader {
    private val loaded by lazy {
        try { System.loadLibrary("clocarmus_tags"); true }
        catch (_: UnsatisfiedLinkError) { false }
        catch (_: SecurityException) { false }
    }

    // The descriptor remains owned by Kotlin and is closed after native work completes.
    external fun readNative(fd: Int, offset: Long, length: Long, extension: String, result: NativeAudioMetadata): Boolean

    suspend fun read(context: Context, document: AudioDocument, id: String, timings: ScanTimings): TrackMenuEntry? {
        val extension = document.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (!loaded) {
            timings.fallback(ScanFallback.NATIVE_UNAVAILABLE)
            return null
        }
        val cancellation = currentCoroutineContext()
        cancellation.ensureActive()
        val metadata = NativeAudioMetadata()
        val success = try {
            timings.measure(ScanStage.TAGLIB) {
                val asset = context.contentResolver.openAssetFileDescriptor(document.uri, "r")
                if (asset == null) {
                    timings.fallback(ScanFallback.OPEN_FAILED)
                    return@measure false
                }
                asset.use {
                    readNative(asset.parcelFileDescriptor.fd, asset.startOffset, asset.declaredLength,
                        extension.takeIf { it in moduleExtensions }.orEmpty(), metadata).also { accepted ->
                        if (!accepted) timings.fallback(ScanFallback.REJECTED)
                    }
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: UnsatisfiedLinkError) { timings.fallback(ScanFallback.NATIVE_UNAVAILABLE); false }
        catch (_: java.io.IOException) { timings.fallback(ScanFallback.OPEN_FAILED); false }
        catch (_: SecurityException) { timings.fallback(ScanFallback.OPEN_FAILED); false }
        catch (_: Exception) { timings.fallback(ScanFallback.ERROR); false }
        cancellation.ensureActive()
        if (!success) return null
        val date = listOfNotNull(metadata.first("DATE"), metadata.first("RELEASEDATE"))
            .firstOrNull { releaseYear(null, it) != null }
        val number = metadata.first("TRACKNUMBER")
        val artwork = timings.measure(ScanStage.ARTWORK) {
            try { metadata.artwork?.let { cacheEmbeddedArtwork(context, it) { cancellation.ensureActive() } } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
        cancellation.ensureActive()
        return TrackMenuEntry(
            title = metadata.first("TITLE") ?: document.name,
            artist = metadata.first("ARTIST") ?: "Unknown artist",
            album = metadata.first("ALBUM") ?: "Unknown album",
            year = releaseYear(null, date), id = id,
            albumArtist = metadata.first("ALBUMARTIST"),
            discNumber = metadata.first("DISCNUMBER")?.substringBefore('/')?.toIntOrNull(),
            trackNumber = number?.substringBefore('/')?.toIntOrNull(),
            durationSeconds = metadata.durationSeconds,
            genres = metadata.tags["GENRE"].orEmpty().toList(),
            tags = TrackTags(artists = metadata.tags["ARTIST"].orEmpty().toList(),
                album = metadata.first("ALBUM"), releaseDate = date, trackNumber = number,
                composer = metadata.first("COMPOSER"),
                unreadFields = setOf("Comment", "Description", "Copyright", "Publisher") +
                    if (number?.contains('/') == true) emptySet() else setOf("Total album tracks")),
            artworkPath = artwork
        )
    }

    // TagLib detects other families by content. Its tracker resolvers need a
    // suffix hint; only these fixed ASCII values cross JNI, never a file path.
    private val moduleExtensions = setOf("mod", "module", "nst", "wow", "s3m", "it", "xm")
}
