package com.example.clocarmus.library

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

internal enum class ScanStage { QUERY, AUDIO, OPEN_AUDIO, DATE_FALLBACK, ARTWORK, COMMIT, PUBLISH }

/** One scan's diagnostics. Worker totals can overlap; they are not wall time.
 * Contains counts and durations only, never music titles, paths or tags.
 */
internal class ScanTimings {
    private val started = System.nanoTime()
    private val durations = AtomicLongArray(ScanStage.entries.size)
    val cached = AtomicLong()
    val reads = AtomicLong()
    val unreliableAttributes = AtomicLong()
    val elapsedMillis get() = (System.nanoTime() - started) / 1_000_000

    fun record(stage: ScanStage, nanos: Long) { durations.addAndGet(stage.ordinal, nanos) }

    fun <T> measure(stage: ScanStage, block: () -> T): T {
        val start = System.nanoTime()
        try { return block() } finally { record(stage, System.nanoTime() - start) }
    }

    fun report(): String = "wallMs=$elapsedMillis reads=${reads.get()} cached=${cached.get()} unreliableAttributes=${unreliableAttributes.get()} " +
        ScanStage.entries.joinToString(" ") { "${it.name.lowercase(java.util.Locale.ROOT)}Ms=${durations.get(it.ordinal) / 1_000_000}" }
}
