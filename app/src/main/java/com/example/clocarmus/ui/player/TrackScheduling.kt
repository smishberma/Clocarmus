package com.example.clocarmus.ui.player

import java.io.Serializable
import java.util.UUID

internal data class QueueOccurrence(val trackId: String, val id: String = UUID.randomUUID().toString()) : Serializable

/** Occurrences are stored in effective playback order, including the established shuffle order. */
internal data class TrackQueue(
    val entries: List<QueueOccurrence> = emptyList(),
    val currentId: String? = null,
    val stopAfterId: String? = null,
    val scheduledIds: List<String> = emptyList(),
    val resumeAfterStop: Boolean = false,
    val originalEntries: List<QueueOccurrence> = entries,
    val consumedIds: Set<String> = emptySet(),
    val replayIds: Set<String> = emptySet()
) : Serializable {
    // Each immutable queue owns its cache. Copies and restored queues resolve their own cursor.
    @Transient
    @Volatile
    private var cachedCurrentIndex: Int? = null
    val currentIndex: Int
        get() {
            if (currentId == null) return -1
            return cachedCurrentIndex ?: entries.indexOfFirst { it.id == currentId }
                .also { cachedCurrentIndex = it }
        }
    val current: QueueOccurrence? get() = entries.getOrNull(currentIndex)

    fun append(trackId: String): TrackQueue {
        val entry = QueueOccurrence(trackId)
        return copy(entries = entries + entry, originalEntries = originalEntries + entry, currentId = currentId ?: if (entries.isEmpty()) entry.id else null)
    }

    fun select(id: String): TrackQueue {
        val target = entries.indexOfFirst { it.id == id }
        if (target < 0) return this
        return selectAt(target, stopAfterId)
    }

    private fun selectAt(target: Int, marker: String?): TrackQueue {
        val forward = if (target > currentIndex) entries.subList((currentIndex).coerceAtLeast(0), target) else emptyList()
        val replays = if (target < currentIndex) entries.subList(target + 1, currentIndex + 1) else emptyList()
        return copy(currentId = entries[target].id, stopAfterId = marker, resumeAfterStop = false,
            consumedIds = consumedIds + forward.map { it.id },
            replayIds = (replayIds - forward.map { it.id }.toSet()) + replays.map { it.id },
            scheduledIds = scheduledIds.filter { scheduled -> entries.indexOfFirst { it.id == scheduled } > target })
            .also { it.cachedCurrentIndex = target }
    }

    fun reorder(originalIds: List<String>, id: String, index: Int): TrackQueue {
        if (entries.map { it.id } != originalIds || entries.none { it.id == id }) return this
        val reordered = entries.filterNot { it.id == id }.toMutableList()
        reordered.add(index.coerceIn(0, reordered.size), entries.first { it.id == id })
        val moved = entries.first { it.id == id }
        val future = reordered.indexOfFirst { it.id == id } > reordered.indexOfFirst { it.id == currentId }
        val crossed = if (id == currentId && reordered.indexOf(moved) < currentIndex)
            entries.subList(reordered.indexOf(moved), currentIndex).mapTo(HashSet()) { it.id } else emptySet()
        val skipped = if (id == currentId && reordered.indexOf(moved) > currentIndex)
            entries.subList(currentIndex + 1, reordered.indexOf(moved) + 1).mapTo(HashSet()) { it.id } else emptySet()
        return copy(entries = reordered, scheduledIds = emptyList(), consumedIds = consumedIds + skipped,
            replayIds = replayIds + crossed + if (future && id in consumedIds) setOf(moved.id) else emptySet())
    }

    fun remove(id: String, available: (String) -> Boolean): TrackQueue {
        val index = entries.indexOfFirst { it.id == id }
        if (index < 0) return this
        val next = if (id == currentId) entries.drop(index + 1).firstOrNull { available(it.trackId) }?.id else currentId
        return copy(entries = entries.filterNot { it.id == id }, originalEntries = originalEntries.filterNot { it.id == id },
            consumedIds = consumedIds - id, replayIds = replayIds - id, currentId = next,
            stopAfterId = stopAfterId?.takeIf { marker -> marker != id && entries.any { it.id == marker && available(it.trackId) } }, scheduledIds = scheduledIds - id,
            resumeAfterStop = if (id == currentId) false else resumeAfterStop)
    }

    fun scheduleOccurrence(id: String, stopAfter: Boolean): TrackQueue {
        val occurrence = entries.firstOrNull { it.id == id } ?: return this
        if (id == currentId) return if (stopAfter) copy(stopAfterId = id) else this
        val reordered = entries.filterNot { it.id == id }.toMutableList()
        val index = reordered.indexOfFirst { it.id == currentId } + 1
        reordered.add(index, occurrence)
        return copy(entries = reordered, currentId = currentId ?: id,
            stopAfterId = if (stopAfter) id else stopAfterId,
            scheduledIds = if (currentId == null) emptyList() else listOf(id) + (scheduledIds - id),
            replayIds = if (id in consumedIds) replayIds + id else replayIds)
    }

    fun resume(available: (String) -> Boolean): QueueCompletion {
        if (!resumeAfterStop) return QueueCompletion(this, current?.let { available(it.trackId) } == true)
        val next = step(1, available)
        return QueueCompletion(next, next.currentId != currentId)
    }

    fun schedule(trackId: String, stopAfter: Boolean = false): TrackQueue {
        val index = currentIndex
        val upcoming = entries.drop(index + 1).firstOrNull { it.trackId == trackId }
        val occurrence = upcoming ?: QueueOccurrence(trackId)
        val reordered = entries.filterNot { it.id == occurrence.id }.toMutableList()
        reordered.add(index + 1, occurrence)
        return copy(entries = reordered,
            originalEntries = if (upcoming == null) originalEntries + occurrence else originalEntries,
            currentId = currentId ?: occurrence.id,
            stopAfterId = if (stopAfter) occurrence.id else stopAfterId,
            scheduledIds = if (currentId == null) emptyList() else listOf(occurrence.id) + scheduledIds.filterNot { it == occurrence.id })
    }

    fun step(direction: Int, available: (String) -> Boolean): TrackQueue {
        val indices = if (direction > 0) (currentIndex + 1)..entries.lastIndex else (currentIndex - 1) downTo 0
        val next = indices.firstOrNull { available(entries[it].trackId) }
        val marker = stopAfterId?.takeIf { id -> entries.any { it.id == id && available(it.trackId) } }
        if (direction < 0) {
            if (next != null) return selectAt(next, marker)
            return copy(stopAfterId = marker).also { it.cachedCurrentIndex = currentIndex }
        }
        val passed = entries.subList(currentIndex.coerceAtLeast(0), next ?: entries.size).mapTo(HashSet()) { it.id }
        return copy(currentId = next?.let { entries[it].id } ?: currentId, stopAfterId = marker,
            consumedIds = consumedIds + passed, replayIds = replayIds - passed,
            resumeAfterStop = if (next == null) resumeAfterStop else false,
            scheduledIds = if (next == null) scheduledIds else scheduledIds.filter { id -> entries.indexOfFirst { it.id == id } > next })
            .also { it.cachedCurrentIndex = next ?: currentIndex }
    }

    /** Move consumed, non-replay tail occurrences into history before the current occurrence. */
    fun eligibleRemainder(): TrackQueue {
        if (currentIndex < 0) return this
        val tail = entries.drop(currentIndex + 1)
        val excluded = tail.filter { it.id in consumedIds && it.id !in replayIds && it.id !in scheduledIds }
        if (excluded.isEmpty()) return this
        val excludedIds = excluded.mapTo(HashSet()) { it.id }
        return copy(entries = entries.take(currentIndex) + excluded + listOfNotNull(current) + tail.filterNot { it.id in excludedIds })
    }

    fun originalRemainder(): TrackQueue {
        val eligible = eligibleRemainder()
        val tail = eligible.entries.drop(eligible.currentIndex + 1)
        val byId = tail.associateBy { it.id }
        val pinned = scheduledIds.mapNotNull(byId::get)
        val scheduled = scheduledIds.toHashSet()
        val rank = originalEntries.withIndex().associate { it.value.id to it.index }
        return eligible.copy(entries = eligible.entries.take(eligible.currentIndex + 1) + pinned +
            tail.filterNot { it.id in scheduled }.sortedBy { rank[it.id] ?: Int.MAX_VALUE })
    }

    fun complete(repeat: Int, available: (String) -> Boolean): QueueCompletion {
        if (currentId != null && currentId == stopAfterId) return QueueCompletion(copy(stopAfterId = null, resumeAfterStop = true,
            consumedIds = consumedIds + currentId, replayIds = replayIds - currentId), false)
        // Explicit next requests take precedence over repeat-one until consumed.
        if (repeat == 1 && scheduledIds.isEmpty()) return QueueCompletion(copy(consumedIds = consumedIds + listOfNotNull(currentId),
            replayIds = replayIds - listOfNotNull(currentId).toSet()), true)
        val next = step(1, available)
        if (next.currentId != currentId) return QueueCompletion(next, true)
        if (repeat == 2) {
            val first = entries.firstOrNull { available(it.trackId) }
            if (first != null) return QueueCompletion(copy(currentId = first.id, scheduledIds = emptyList(), consumedIds = emptySet(), replayIds = emptySet()), true)
        }
        return QueueCompletion(next, false)
    }

    companion object {
        // Keep Java-serialized demo sessions readable after adding the transient cache.
        private const val serialVersionUID = 6222741187841300484L

        fun occurrences(ids: List<String>): List<QueueOccurrence> {
            val session = UUID.randomUUID().toString()
            return ids.mapIndexed { index, track -> QueueOccurrence(track, "$session:$index") }
        }

        fun fromTracks(ids: List<String>, selected: String?, shuffle: Boolean = false): TrackQueue =
            fromTrackIndex(ids, ids.indexOf(selected), shuffle)

        fun fromTrackIndex(ids: List<String>, index: Int, shuffle: Boolean = false): TrackQueue {
            val entries = occurrences(ids)
            val current = entries.getOrNull(index)
            val ordered = if (shuffle && current != null) listOf(current) + entries.filterNot { it.id == current.id }.shuffled() else entries
            return TrackQueue(ordered, current?.id, originalEntries = entries,
                consumedIds = if (shuffle) emptySet() else entries.subList(0, index.coerceAtLeast(0)).mapTo(HashSet()) { it.id })
                .also { it.cachedCurrentIndex = if (shuffle && current != null) 0 else index }
        }
    }
}
internal fun TrackQueue.excludingTracks(excluded: Set<String>, available: (String) -> Boolean): TrackQueue {
    if (excluded.isEmpty()) return this
    val removed = (entries.asSequence() + originalEntries.asSequence())
        .filter { it.trackId in excluded }.mapTo(hashSetOf()) { it.id }
    if (removed.isEmpty()) return this
    val currentRemoved = currentId in removed
    val next = if (currentRemoved) entries.drop(currentIndex + 1)
        .firstOrNull { it.id !in removed && available(it.trackId) } else null
    val advanced = if (next != null) select(next.id) else this
    return advanced.copy(
        entries = entries.filterNot { it.id in removed },
        originalEntries = originalEntries.filterNot { it.id in removed },
        currentId = if (currentRemoved) next?.id else currentId,
        stopAfterId = stopAfterId?.takeUnless(removed::contains),
        scheduledIds = if (currentRemoved && next == null) emptyList() else advanced.scheduledIds.filterNot(removed::contains),
        resumeAfterStop = !currentRemoved && resumeAfterStop,
        consumedIds = advanced.consumedIds - removed,
        replayIds = advanced.replayIds - removed
    )
}

internal data class QueueCompletion(val queue: TrackQueue, val playing: Boolean)

/** Constant-space preview for virtualized rows; only a drop commits a new queue list. */
internal fun <T> movedRowPreview(entries: List<T>, from: Int, to: Int): List<T> {
    if (from !in entries.indices || from == to) return entries
    val target = to.coerceIn(entries.indices)
    return object : AbstractList<T>() {
        override val size get() = entries.size
        override fun get(index: Int): T = entries[when {
            index == target -> from
            from < target && index in from until target -> index + 1
            from > target && index in (target + 1)..from -> index - 1
            else -> index
        }]
    }
}
