package com.example.clocarmus.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScanReadQueueTest {
    @Test fun readsOverlapWithinBoundAndApplyInDiscoveryOrder() = runTest {
        var active = 0
        var peak = 0
        val applied = mutableListOf<Int>()
        val queue = ScanReadQueue<Int>(this, 4) { applied.add(it) }
        repeat(100) { index ->
            queue.submit {
                active++
                peak = maxOf(peak, active)
                try { delay(if (index % 4 == 0) 100 else 10); index }
                finally { active-- }
            }
        }
        queue.drain()
        assertEquals(4, peak)
        assertEquals(0, active)
        assertEquals((0 until 100).toList(), applied)
        assertEquals(2500L, testScheduler.currentTime)
    }

    @Test fun cancellationRetainsCompletedReadsBehindBlockedReadAndJoinsWorkers() = runTest {
        val applied = mutableListOf<Int>()
        var active = 0
        val gate = CompletableDeferred<Unit>()
        val job = launch {
            val queue = ScanReadQueue<Int>(this, 3) { applied.add(it) }
            try {
                queue.submit { active++; try { gate.await(); 1 } finally { active-- } }
                queue.submit { 2 }
                queue.submit { 3 }
                queue.drain()
            } finally { queue.cancelAndDrainCompleted() }
        }
        runCurrent()
        assertTrue(applied.isEmpty())
        job.cancelAndJoin()
        assertEquals(listOf(2, 3), applied)
        assertEquals(0, active)
    }
}
