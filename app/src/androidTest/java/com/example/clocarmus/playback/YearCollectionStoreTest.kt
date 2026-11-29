@file:Suppress("DEPRECATION")
package com.example.clocarmus.playback

import android.content.ContextWrapper
import android.test.InstrumentationTestCase
import com.example.clocarmus.playback.shuffle.ShuffleCollection
import com.example.clocarmus.playback.shuffle.ShuffleSession
import com.example.clocarmus.ui.player.DemoSession
import com.example.clocarmus.ui.player.TrackQueue
import java.io.File

class YearCollectionStoreTest : InstrumentationTestCase() {
    fun testYearAndExistingCollectionsRoundTrip() {
        val directory = File(instrumentation.targetContext.cacheDir, "year-store-test").apply { deleteRecursively(); mkdirs() }
        val context = object : ContextWrapper(instrumentation.targetContext) {
            override fun getFilesDir() = directory
        }
        try {
            for (source in listOf(ShuffleCollection(kind = "year", year = "2004", query = "Sun"),
                ShuffleCollection(kind = "year", year = "Unknown year"), ShuffleCollection(kind = "all"))) {
                val queue = TrackQueue.fromTracks(listOf("a", "b"), "a", true)
                val checkpoint = PlaybackCheckpoint(DemoSession(queue, 3f, true, 0),
                    shuffleSession = ShuffleSession(collection = source, retained = listOf("a", "b")))
                PlaybackStore(context).save(checkpoint)
                val restored = PlaybackStore(context).load()!!
                assertEquals(source, restored.shuffleSession!!.collection)
                assertEquals(source.key, restored.shuffleSession!!.collection.key)
                assertEquals(queue, restored.session.queue)
            }
        } finally { directory.deleteRecursively() }
    }
}
