package com.example.clocarmus.library

import com.example.clocarmus.ui.player.*
import java.io.Serializable

internal data class LibraryDirectory(val source: String, val id: String, val name: String, val parent: String?, val available: Boolean = true) : Serializable

internal enum class Availability { AVAILABLE, DISCONNECTED, ACCESS_LOST, MISSING, UNREADABLE }
internal data class LibraryPath(val source: String, val directories: List<String>, val names: List<String>) : Serializable
internal data class LibraryRecord(
    val id: String, val location: String, val uri: String, val filename: String,
    val size: Long, val modified: Long, val fingerprint: String,
    val track: TrackMenuEntry, val importedAt: Long,
    val paths: List<LibraryPath>, val availability: Availability = Availability.AVAILABLE
) : Serializable
internal data class ScanSummary(
    val added: Int = 0, val updated: Int = 0, val missing: Int = 0,
    val failures: List<String> = emptyList(), val incomplete: Boolean = false,
    val running: Boolean = false, val elapsedMillis: Long = 0,
    val passId: Long = 0, val cancelled: Boolean = false, val diagnostics: String = ""
)

/** The unfiltered record index also covers tracks hidden by the active folder filter. */
internal data class IndexedRecords(val records: List<LibraryRecord>) {
    val byId = records.associateBy { it.id }
}

internal data class LibraryTrackIndex(
    val all: IndexedRecords,
    val filteredOutIds: Set<String>
) {
    val tracks = all.records.mapNotNull { record ->
        if (record.id in filteredOutIds) null
        else record.track.copy(id = record.id, available = record.availability == Availability.AVAILABLE)
    }
    val tracksById = tracks.associateBy { it.id }
}

internal data class LibrarySnapshot(
    private val index: LibraryTrackIndex = LibraryTrackIndex(IndexedRecords(emptyList()), emptySet()),
    val playlists: PlaylistLibrary = PlaylistLibrary(),
    val folders: FolderTree = FolderTree(emptyList()), val version: Long = 0,
    val summary: ScanSummary = ScanSummary(), val ready: Boolean = false,
    val folderFilter: FolderFilter = FolderFilter(),
    val filterFolders: List<FilterFolder> = emptyList(),
    val portablePlaylists: List<IndexedPlaylist> = emptyList(),
    val podcastExcludedIds: Set<String> = emptySet()
) {
    constructor(
        records: List<LibraryRecord>, playlists: PlaylistLibrary = PlaylistLibrary(),
        folderFilter: FolderFilter = FolderFilter(), filteredOutIds: Set<String> = emptySet(),
        ready: Boolean = false
    ) : this(LibraryTrackIndex(IndexedRecords(records), filteredOutIds), playlists, folderFilter = folderFilter, ready = ready)

    val records get() = index.all.records
    val byId get() = index.all.byId
    val filteredOutIds get() = index.filteredOutIds
    val indexedTrackCount get() = records.size - podcastExcludedIds.size
    val tracks get() = index.tracks
    val tracksById get() = index.tracksById

    fun withTracks(records: List<LibraryRecord>, filteredOutIds: Set<String>): LibrarySnapshot {
        val all = if (records === this.records) index.all else IndexedRecords(records)
        if (all === index.all && filteredOutIds == this.filteredOutIds) return this
        return copy(index = LibraryTrackIndex(all, filteredOutIds))
    }

    fun sharesTrackInputsWith(other: LibrarySnapshot): Boolean = index === other.index
}

internal fun PlaylistLibrary.retaining(ids: Set<String>): PlaylistLibrary {
    fun <T> List<T>.retainKnown(trackId: (T) -> String): List<T> =
        if (all { trackId(it) in ids }) this else filter { trackId(it) in ids }

    val retainedCustom = custom.map { playlist ->
        val tracks = playlist.tracks.retainKnown { it }
        if (tracks === playlist.tracks) playlist else playlist.copy(tracks = tracks)
    }
    return copy(
        custom = if (retainedCustom == custom) custom else retainedCustom,
        favorites = favorites.retainKnown { it.id },
        imported = imported.retainKnown { it.id },
        played = played.retainKnown { it.id }
    )
}

/** A fingerprint is relocation evidence only when exactly one old and one new copy exist.
 * The caller must establish complete absence of the old location first.
 */
internal fun relocationMatches(old: List<LibraryRecord>, incoming: List<LibraryRecord>, missing: Set<String>): Map<String, String> {
    val oldHashes = old.groupBy { it.fingerprint }
    val newHashes = incoming.groupBy { it.fingerprint }
    return incoming.mapNotNull { candidate ->
        val previous = oldHashes[candidate.fingerprint]?.singleOrNull()
        if (candidate.fingerprint.isNotEmpty() && previous != null && previous.id in missing &&
            newHashes[candidate.fingerprint]?.size == 1) candidate.id to previous.id else null
    }.toMap()
}
