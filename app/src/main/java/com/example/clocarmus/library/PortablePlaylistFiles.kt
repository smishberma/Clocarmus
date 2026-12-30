package com.example.clocarmus.library

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.IOException

private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
private const val DOWNLOADS = "com.android.providers.downloads.documents"
private const val PRIMARY_VOLUME = "$EXTERNAL_STORAGE:primary"
private const val MAX_PLAYLIST_BYTES = 8 * 1024 * 1024

internal fun playlistRoot(source: String): PlaylistRoot {
    val tree = Uri.parse(source)
    if (tree.authority == EXTERNAL_STORAGE) {
        externalStoragePath(tree, DocumentsContract.getTreeDocumentId(tree))?.let { return it }
    }
    return PlaylistRoot(source, emptyList(), volumeRelative = false)
}

internal fun Uri.playlistDocumentId(): String? = try {
    DocumentsContract.getDocumentId(this)
} catch (_: IllegalArgumentException) {
    null
}

@Suppress("DEPRECATION") // Optional path metadata is only used to write relative references.
internal fun playlistDestination(resolver: ContentResolver, uri: Uri, documentId: String?): PlaylistRoot? {
    if (documentId != null) {
        externalStoragePath(uri, documentId)?.let { return it.copy(directories = it.directories.dropLast(1)) }
        if (uri.authority == DOWNLOADS) {
            if (documentId.startsWith("raw:")) return primaryPlaylistDestination(documentId.removePrefix("raw:"))
            // A new document created in the Downloads root uses a DownloadManager row ID.
            // Its nested filesystem folders return raw IDs instead.
            if (documentId.toLongOrNull() != null) {
                return PlaylistRoot(PRIMARY_VOLUME, listOf(Environment.DIRECTORY_DOWNLOADS))
            }
        }
    }
    // Some save pickers return a FileProvider URI and expose a local path as metadata.
    // Use it only to construct the playlist references. The selected URI grants write access.
    val path = resolver.optionalColumn(uri, MediaStore.MediaColumns.DATA) { cursor, column -> cursor.getString(column) }
    return path?.let(::primaryPlaylistDestination)
}

private fun primaryPlaylistDestination(path: String): PlaylistRoot? {
    val primary = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
    if (!path.startsWith(primary)) return null
    val parts = path.removePrefix(primary).split('/')
    if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
    return PlaylistRoot(PRIMARY_VOLUME, parts.dropLast(1))
}

private fun externalStoragePath(uri: Uri, id: String): PlaylistRoot? {
    if (uri.authority != EXTERNAL_STORAGE || ':' !in id) return null
    val volume = id.substringBefore(':')
    val path = id.substringAfter(':').split('/').filter(String::isNotEmpty)
    return if (volume == "home") PlaylistRoot(PRIMARY_VOLUME, listOf(Environment.DIRECTORY_DOCUMENTS) + path)
        else PlaylistRoot("$EXTERNAL_STORAGE:$volume", path)
}

private inline fun <T> ContentResolver.optionalColumn(
    uri: Uri, name: String, read: (Cursor, Int) -> T
): T? = try {
    query(uri, arrayOf(name), null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(name)
        if (column >= 0 && cursor.moveToFirst() && !cursor.isNull(column)) read(cursor, column) else null
    }
} catch (_: RuntimeException) {
    // Providers may omit optional metadata or offer just a write grant.
    null
}

internal data class PlaylistFile(
    val uri: Uri, val location: String, val name: String, val directory: LibraryPath,
    val size: Long = -1, val modified: Long = 0
) {
    val id get() = portablePlaylistId(location)
}

internal interface PortablePlaylistAccess {
    fun hasWriteGrant(source: String): Boolean
    fun read(uri: Uri): ByteArray
    fun export(uri: Uri, bytes: ByteArray)
    fun delete(uri: Uri)
    suspend fun write(uri: Uri, expected: ByteArray, bytes: ByteArray, beforeWrite: suspend () -> Unit)
}

internal class PortablePlaylistFiles(private val context: Context) : PortablePlaylistAccess {
    private val resolver get() = context.contentResolver

    override fun hasWriteGrant(source: String) = resolver.persistedUriPermissions.any { it.uri.toString() == source && it.isWritePermission }

    override fun read(uri: Uri): ByteArray = resolver.openInputStream(uri)?.use { stream ->
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            check(output.size() + count <= MAX_PLAYLIST_BYTES) { "Playlist file is too large" }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: throw IOException("Playlist file unavailable")

    override fun export(uri: Uri, bytes: ByteArray) {
        fun size() = resolver.optionalColumn(uri, OpenableColumns.SIZE) { cursor, column -> cursor.getLong(column) }
        check((size() ?: 0) <= 0) { "Choose a new playlist file." }
        val stream = try {
            resolver.openOutputStream(uri, "w")
        } catch (exception: UnsupportedOperationException) {
            // Legacy file pickers can create the file before failing to open a writable
            // proxy for it. Once the empty file exists, the provider can open it directly.
            if (size() != 0L) throw exception
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("Could not open the export file")
        stream.use { it.write(bytes) }
    }

    override fun delete(uri: Uri) {
        check(DocumentsContract.deleteDocument(resolver, uri)) { "Could not delete the playlist file" }
    }

    override suspend fun write(uri: Uri, expected: ByteArray, bytes: ByteArray, beforeWrite: suspend () -> Unit) {
        check(bytes.size <= MAX_PLAYLIST_BYTES) { "Playlist file is too large" }
        val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Playlist file is read-only or unavailable")
        descriptor.use {
            val fd = it.fileDescriptor
            check(readDescriptor(fd).contentEquals(expected)) { "The playlist changed in storage. Rescan and try again." }
            beforeWrite()
            check(readDescriptor(fd).contentEquals(expected)) { "The playlist changed in storage. Rescan and try again." }
            Os.lseek(fd, 0, OsConstants.SEEK_SET)
            var offset = 0
            while (offset < bytes.size) {
                val count = Os.write(fd, bytes, offset, bytes.size - offset)
                if (count <= 0) throw IOException("Incomplete playlist write")
                offset += count
            }
            Os.ftruncate(fd, bytes.size.toLong())
            Os.fsync(fd)
        }
        check(read(uri).contentEquals(bytes)) { "Could not verify the saved playlist file" }
    }

    private fun readDescriptor(fd: FileDescriptor): ByteArray {
        Os.lseek(fd, 0, OsConstants.SEEK_SET)
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = Os.read(fd, buffer, 0, buffer.size)
            if (count == 0) break
            check(output.size() + count <= MAX_PLAYLIST_BYTES) { "Playlist file is too large" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}

internal fun playlistTrackPaths(records: List<LibraryRecord>, sources: Set<String>): List<PlaylistTrackPath> {
    val roots = sources.associateWith(::playlistRoot)
    return records.flatMap { record ->
        if (record.availability != Availability.AVAILABLE) emptyList() else record.paths.mapNotNull { path ->
            roots[path.source]?.let { PlaylistTrackPath(it, path.names + record.filename, record.id) }
        }
    }
}

/** Shared by scans and edits until the record list or accessible grants change. */
internal class PlaylistResolver(
    private val records: List<LibraryRecord>, private val sources: Set<String>, subtree: PodcastSubtree
) {
    private val index by lazy {
        val music = if (subtree.configured) records.filterNot(subtree::contains) else records
        PlaylistPaths(playlistTrackPaths(music, sources))
    }

    fun matches(records: List<LibraryRecord>, sources: Set<String>) =
        this.records === records && this.sources == sources

    fun membership(document: PlaylistDocument, directory: LibraryPath) =
        index.membership(document, playlistRoot(directory.source), directory.names)

    fun reference(directory: LibraryPath, track: LibraryRecord?): String? {
        if (track == null) return null
        val paths = playlistTrackPaths(listOf(track), sources)
        return index.relative(playlistRoot(directory.source), directory.names, track.id, paths)
    }
}
