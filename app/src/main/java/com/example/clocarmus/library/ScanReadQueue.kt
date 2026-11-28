package com.example.clocarmus.library

import java.util.ArrayDeque
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/** A bounded window of reads with deterministic, single-owner result application.
 * The caller catches per-file read failures; failed persistence must
 * propagate to the scan owner. No worker changes the repository or playlist state.
 */
internal class ScanReadQueue<T>(
    private val scope: CoroutineScope,
    private val parallelism: Int,
    private val apply: suspend (T) -> Unit
) {
    private val pending = ArrayDeque<Deferred<T>>()

    init { require(parallelism > 0) }

    suspend fun submit(read: suspend () -> T) {
        if (pending.size == parallelism) drainOne()
        pending.addLast(scope.async { read() })
    }

    private suspend fun drainOne() {
        // Keep the entry until await succeeds so cancellation can still retain a
        // completed read while an earlier, slower read is being cancelled.
        val result = pending.first.await()
        apply(result)
        pending.removeFirst()
    }

    suspend fun drain() {
        while (pending.isNotEmpty()) drainOne()
    }

    suspend fun cancelAndDrainCompleted() = withContext(NonCancellable) {
        pending.forEach { if (!it.isCompleted) it.cancel() }
        pending.forEach { it.join() }
        while (pending.isNotEmpty()) {
            val read = pending.removeFirst()
            if (!read.isCancelled) apply(read.await())
        }
    }
}
