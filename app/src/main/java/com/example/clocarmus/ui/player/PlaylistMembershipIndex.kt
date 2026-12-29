package com.example.clocarmus.ui.player

import androidx.collection.MutableObjectIntMap
import androidx.collection.MutableScatterSet
import androidx.collection.ObjectIntMap
import androidx.collection.ScatterSet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import com.example.clocarmus.library.IndexedPlaylist
import com.example.clocarmus.library.PlaylistMembership
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Immutable inputs are replaced on edit. Comparing lists by value here can itself scan a whole file. */
internal class MembershipInputs(
    library: PlaylistLibrary, val files: List<IndexedPlaylist>
) {
    val custom = library.custom
    val favorites = library.favorites

    override fun equals(other: Any?) = other is MembershipInputs &&
        custom === other.custom && favorites === other.favorites && files === other.files

    override fun hashCode() = 31 * (31 * System.identityHashCode(custom) +
        System.identityHashCode(favorites)) + System.identityHashCode(files)
}

internal class PlaylistMembershipIndex private constructor(
    val inputs: MembershipInputs,
    val sortedCustom: List<SavedPlaylist>,
    val favorites: Set<String>,
    private val local: Group,
    private val portable: Group
) {
    private class Positions(val source: List<String?>, val last: ObjectIntMap<String>)
    private class Group(val rows: Map<String, Positions>, val members: ScatterSet<String>)

    fun contains(track: String) = track in favorites || track in local.members || track in portable.members

    fun contains(playlist: SavedPlaylist, track: String) =
        track in local.rows.getValue(playlist.id).last

    fun lastIndex(playlist: IndexedPlaylist, track: String) =
        portable.rows.getValue(playlist.id).last.getOrDefault(track, -1)

    companion object {
        suspend fun build(inputs: MembershipInputs, previous: PlaylistMembershipIndex? = null): PlaylistMembershipIndex {
            val sameCustom = previous?.takeIf { inputs.custom === it.inputs.custom }
            val sameFavorites = previous?.takeIf { inputs.favorites === it.inputs.favorites }
            val sameFiles = previous?.takeIf { inputs.files === it.inputs.files }
            return PlaylistMembershipIndex(
                inputs,
                sameCustom?.sortedCustom ?: inputs.custom.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
                sameFavorites?.favorites ?: inputs.favorites.mapTo(HashSet()) { it.id },
                sameCustom?.local ?: group(inputs.custom, previous?.local, { it.id }, { it.tracks }),
                sameFiles?.portable ?: group(inputs.files, previous?.portable, { it.id }, { it.trackIds })
            )
        }

        private suspend fun <T> group(
            playlists: List<T>, previous: Group?, id: (T) -> String, tracks: (T) -> List<String?>
        ): Group {
            val rows = HashMap<String, Positions>()
            val members = MutableScatterSet<String>()
            for (playlist in playlists) {
                coroutineContext.ensureActive()
                val key = id(playlist)
                val source = tracks(playlist)
                val positions = previous?.rows?.get(key)?.takeIf { it.source === source }
                    ?: Positions(source, source.lastPositions())
                rows[key] = positions
                positions.last.forEachKey { members.add(it) }
            }
            return Group(rows, members)
        }

        private suspend fun List<String?>.lastPositions(): ObjectIntMap<String> {
            // Keep positions unboxed. Later occurrences overwrite the same slot.
            val positions = MutableObjectIntMap<String>(initialCapacity = minOf(size, 6))
            val context = coroutineContext
            var visited = 0
            fun record(index: Int, id: String?) {
                if (visited++ % 4096 == 0) context.ensureActive()
                if (id != null) positions[id] = index
            }
            if (this is PlaylistMembership) forEachRunEnd(::record) else forEachIndexed(::record)
            return positions
        }
    }
}

@Composable
internal fun rememberPlaylistMembership(inputs: MembershipInputs): PlaylistMembershipIndex? =
    produceState<PlaylistMembershipIndex?>(null, inputs) {
        val previous = value
        value = withContext(Dispatchers.Default) { PlaylistMembershipIndex.build(inputs, previous) }
    }.value
