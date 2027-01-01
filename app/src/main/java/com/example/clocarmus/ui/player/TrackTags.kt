package com.example.clocarmus.ui.player

import java.io.Serializable

/** Saved file tags, kept separately from normalized browser labels and library fallbacks.
 * null on TrackMenuEntry means no metadata snapshot; an empty snapshot means known absent tags.
 * The library retains this snapshot even while the source is disconnected.
 */
internal data class TrackTags(
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val releaseDate: String? = null,
    val totalAlbumTracks: String? = null,
    val trackNumber: String? = null,
    val composer: String? = null,
    val unreadFields: Set<String> = emptySet()
) : Serializable {
    fun fields(): List<Pair<String, String?>> {
        val compound = trackNumber?.split('/', limit = 2).orEmpty()
        val date = releaseDate?.takeIf { it.isNotBlank() }
        val year = date?.let { Regex("^\\s*(\\d{4})(?:$|[-/.T\\s])").find(it)?.groupValues?.get(1) ?: it }
        return listOf(
            "Artist(s)" to artists.filterNot { it.isBlank() }.joinToString(", "),
            "Album" to album, "Year" to year,
            "Total album tracks" to (totalAlbumTracks?.takeIf { it.isNotBlank() } ?: compound.getOrNull(1)),
            "Track number" to compound.firstOrNull(), "Composer" to composer
        ).map { (label, value) -> label to value?.takeIf { it.isNotBlank() } }
    }

    private companion object {
        // Match existing library snapshots so deserialization skips the retired fields.
        private const val serialVersionUID = 802702843353538091L
    }
}

internal data class TrackInfoContent(val fields: List<Pair<String, String?>>, val notice: String?)
/** File type comes from the cached provider filename, never the song title or document URI. */
internal fun trackFileType(filename: String?): String? {
    val name = filename?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val extension = name.substringAfterLast('.', "").takeIf { it.isNotBlank() && name.substringBeforeLast('.').isNotBlank() }
        ?.uppercase(java.util.Locale.ROOT) ?: return null
    return if (extension == "M4A") "M4A (AAC)" else extension
}

internal fun trackInfoContent(track: TrackMenuEntry?, filename: String? = null, filePath: String? = null,
    fileSizeBytes: Long? = null, podcasts: Boolean = false): TrackInfoContent {
    val fileType = trackFileType(filename)
    val fileSize = fileSizeBytes?.takeIf { it >= 0 }?.let {
        String.format(java.util.Locale.ROOT, "%.2f MB", it / 1_000_000.0)
    }
    val fileFields = listOf("File type" to fileType, "File path" to filePath?.takeIf { it.isNotBlank() },
        "File size" to fileSize)
    return when {
        track == null || (!track.available && track.tags == null) ->
            TrackInfoContent(if (track != null) fileFields.filter { it.second != null } else emptyList(),
                "File unavailable — no saved tags available")
        else -> TrackInfoContent(fileFields + (track.tags ?: TrackTags()).fields().mapNotNull { (label, value) ->
            val title = if (podcasts) when (label) {
                "Artist(s)" -> "Podcast"
                "Album" -> "Show"
                "Track number" -> "Episode number"
                "Total album tracks", "Composer" -> return@mapNotNull null
                else -> label
            } else label
            title to if (label in track.tags?.unreadFields.orEmpty() && value == null) "Not read" else value
        }, if (!track.available) "File unavailable — showing saved tags" else null)
    }
}
