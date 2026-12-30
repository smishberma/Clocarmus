package com.example.clocarmus.library

import android.net.Uri
import android.provider.DocumentsContract

internal const val PODCAST_DIRECTORY_PREFS = "podcast-directory"

internal fun externalStorageDescendant(root: String, document: String): Boolean =
    root == document || document.startsWith(root.trimEnd('/') + "/") ||
        (root.endsWith(':') && document.startsWith(root))

/** Document IDs are opaque except for the platform ExternalStorageProvider's documented paths. */
internal data class PodcastSubtree(private val tree: String?, private val observedLocations: Set<String>) {
    private val uri = tree?.let(Uri::parse)
    private val root = uri?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrNull() }

    val configured get() = root != null

    fun contains(authority: String?, document: String): Boolean {
        val id = root ?: return false
        return authority == uri?.authority && (id == document ||
            "$authority:$document" in observedLocations ||
            (authority == "com.android.externalstorage.documents" && externalStorageDescendant(id, document)))
    }

    fun containsUri(value: String): Boolean {
        if (!configured) return false
        val document = Uri.parse(value)
        val id = runCatching {
            if (document.pathSegments.size == 2 && document.pathSegments.first() == "tree")
                DocumentsContract.getTreeDocumentId(document)
            else DocumentsContract.getDocumentId(document)
        }.getOrNull() ?: return false
        return contains(document.authority, id)
    }

    fun contains(record: LibraryRecord): Boolean = containsUri(record.uri) ||
        record.paths.any { path -> containsUri(path.source) || path.directories.any(::containsUri) }
}

internal fun LibraryRecord.podcastMetadata(): LibraryRecord = copy(
    track = track.copy(artist = track.tags?.artists?.firstOrNull { it.isNotBlank() }
        ?: track.albumArtist?.takeIf { it.isNotBlank() } ?: "Unknown")
)
