package com.example.clocarmus.library

import java.io.Serializable
import java.security.MessageDigest

/** A snapshot retains membership and the revision of the separately stored file. */
internal data class IndexedPlaylist(
    val source: String, val uri: String, val location: String, val filename: String,
    val directory: LibraryPath, val revision: String, val trackIds: List<String?>,
    val available: Boolean = true, val interruptedWrite: Boolean = false,
    private val contentsRead: Boolean? = null
) : Serializable {
    val id get() = portablePlaylistId(location)
    val name get() = filename.substringBeforeLast('.')

    // Older indexes used the empty revision for unread placeholders and real empty files.
    val canExport get() = contentsRead ?: (available || revision != emptyPlaylistRevision)

    private companion object {
        const val serialVersionUID = 1L
    }
}

internal fun playlistRevision(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

private val emptyPlaylistRevision = playlistRevision(byteArrayOf())

/** Runs preserve individual occurrence positions, including consecutive unresolved paths. */
internal class PlaylistMembership private constructor(
    private val ids: Array<String?>, private val ends: IntArray?
) : AbstractList<String?>(), Serializable {
    override val size get() = ends?.last() ?: ids.size

    override fun get(index: Int): String? {
        if (ends == null) return ids[index]
        if (index !in indices) throw IndexOutOfBoundsException()
        val found = ends.binarySearch(index + 1)
        return ids[if (found >= 0) found else found.inv()]
    }

    override fun contains(element: String?) = element in ids

    override fun lastIndexOf(element: String?): Int {
        val index = ids.lastIndexOf(element)
        return if (index < 0 || ends == null) index else ends[index] - 1
    }

    // Skip repeated occurrences while retaining their original end positions for edits.
    internal inline fun forEachRunEnd(visit: (Int, String?) -> Unit) {
        for (i in ids.indices) visit(ends?.let { it[i] - 1 } ?: i, ids[i])
    }

    companion object {
        private const val serialVersionUID = 1L

        fun from(ids: List<String?>): PlaylistMembership = pack(ids.toTypedArray())

        fun pack(ids: Array<String?>): PlaylistMembership {
            var runs = 0
            for (i in ids.indices) if (i == 0 || ids[i] != ids[i - 1]) runs++
            if (runs > ids.size / 2 || runs == 0) return PlaylistMembership(ids, null)
            val values = arrayOfNulls<String>(runs)
            val ends = IntArray(runs)
            var run = -1
            for (i in ids.indices) {
                if (i == 0 || ids[i] != ids[i - 1]) values[++run] = ids[i]
                ends[run] = i + 1
            }
            return PlaylistMembership(values, ends)
        }
    }
}

internal fun PlaylistPaths.membership(
    document: PlaylistDocument, root: PlaylistRoot, directory: List<String>
): PlaylistMembership {
    var lastPath: String? = null
    var lastId: String? = null
    val paths = document.paths
    val ids = Array(paths.size) { index ->
        val path = paths[index]
        if (path != lastPath) {
            lastId = resolve(root, directory, path)
            lastPath = path
        }
        lastId
    }
    return PlaylistMembership.pack(ids)
}

/** Apply the same occurrence edit as the document when its resolution inputs still match. */
internal fun PortablePlaylistEdit.editMembership(ids: List<String?>): List<String?> {
    val result = when (this) {
        is PortablePlaylistEdit.Add -> Array(ids.size + 1) { if (it == ids.size) trackId else ids[it] }
        is PortablePlaylistEdit.Remove -> Array(ids.size - 1) { if (it < index) ids[it] else ids[it + 1] }
        is PortablePlaylistEdit.Move -> Array(ids.size) {
            when {
                it == to -> ids[from]
                it in from until to -> ids[it + 1]
                it > to && it <= from -> ids[it - 1]
                else -> ids[it]
            }
        }
        is PortablePlaylistEdit.Restore -> return ids
        is PortablePlaylistEdit.Delete -> error("Deleted playlists have no membership")
    }
    return PlaylistMembership.pack(result)
}
