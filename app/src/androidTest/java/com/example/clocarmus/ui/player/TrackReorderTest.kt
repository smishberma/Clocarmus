package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.clocarmus.MainActivity
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
class TrackReorderTest : InstrumentationTestCase() {
    fun testQueuePreviewReversesAndDropMovesOnlyTheGrabbedOccurrence() {
        val initial = TrackQueue.fromTracks(listOf("A", "Repeat", "B", "Repeat", "C"), "Repeat")
        val queue = mutableStateOf(initial)
        val playing = mutableStateOf(false)
        val drops = AtomicInteger()
        val scroll = LazyListState()
        val frameRequests = AtomicInteger()
        val tracksById = tracks(initial.entries.map { it.trackId }.distinct()).associateBy { it.id }
        withPane(frameRequests) { grid, inactivity ->
            QueuePane(grid, queue.value, tracksById, playing.value, true,
                scroll, inactivity, true, {}, {}, {}, { original, id, target ->
                    drops.incrementAndGet()
                    queue.value = queue.value.reorder(original, id, target)
                })
        }.use { pane ->
            val first = awaitBounds("A")
            fun slot(id: String) = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.index
            val b = initial.entries[2].id
            val pitch = scroll.layoutInfo.visibleItemsInfo[1].offset
            val x = pane.x(116)
            val y = first.exactCenterY() + pitch
            val touch = Touch(x, y)
            touch.move(y + pitch * 0.65f)
            assertEquals(2, slot(b))
            touch.move(y + pitch * 1.2f)
            await("B shifted up") { slot(b) == 1 }
            assertNoAutoScrollFrames(frameRequests)
            assertEquals(initial, queue.value)
            touch.move(y + pitch * 0.7f)
            await("B returned to its slot") { slot(b) == 2 }
            touch.move(y + pitch * 2.2f)
            assertNoAutoScrollFrames(frameRequests)
            instrumentation.runOnMainSync {
                queue.value = queue.value.select(initial.entries.last().id)
                playing.value = true
            }
            touch.end()
            await { drops.get() == 1 }
            val expected = initial.entries.toMutableList().apply { add(3, removeAt(1)) }
            assertEquals(expected, queue.value.entries)
            assertEquals(initial.entries.last().id, queue.value.currentId)
            assertTrue(playing.value)

            await("Queue rows became interactive after settling") {
                generateSequence(findNode("A")) { it.parent }.any { it.isEnabled && it.isClickable }
            }
            val cancelY = first.exactCenterY()
            val cancelled = Touch(x, cancelY)
            cancelled.move(cancelY + pitch * 1.4f)
            await("Cancellation preview moved B") { slot(b) == 0 }
            assertNoAutoScrollFrames(frameRequests)
            cancelled.end(cancel = true)
            await("Cancellation restored B") { slot(b) == 1 }
            assertEquals(1, drops.get())
            assertEquals(expected, queue.value.entries)
        }
    }

    fun testQueueAutoScrollSuspendsInCenterAndAtHardBoundary() {
        val ids = List(24) { "Queue track $it" }
        val initial = TrackQueue.fromTracks(ids, ids.first())
        val queue = mutableStateOf(initial)
        val scroll = LazyListState()
        val frameRequests = AtomicInteger()
        val drops = AtomicInteger()
        val tracksById = tracks(ids).associateBy { it.id }
        withPane(frameRequests) { grid, inactivity ->
            QueuePane(grid, queue.value, tracksById, false, true, scroll, inactivity, true, {}, {}, {},
                { original, id, target ->
                    queue.value = queue.value.reorder(original, id, target)
                    drops.incrementAndGet()
                })
        }.use { pane ->
            val start = awaitBounds(ids.first()).exactCenterY()
            val drag = Touch(pane.x(116), start)
            val center = pane.y(600)
            val edge = pane.y(998)
            drag.move(center)
            await("Center drag preview moved the neighbor") {
                scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == initial.entries[1].id }?.index == 0
            }
            assertNoAutoScrollFrames(frameRequests)
            assertEquals(0, scroll.firstVisibleItemIndex)

            drag.move(edge)
            await("Entering the edge started auto-scroll") { scroll.firstVisibleItemIndex >= 2 }
            val firstIndex = scroll.firstVisibleItemIndex
            await("Held edge kept scrolling") { scroll.firstVisibleItemIndex > firstIndex }
            assertTrue(frameRequests.get() > 0)

            drag.move(center)
            assertNoAutoScrollFrames(frameRequests)
            assertTrue(scroll.canScrollForward)
            drag.move(edge)
            await("Held edge reached the hard boundary") { !scroll.canScrollForward }
            assertNoAutoScrollFrames(frameRequests)

            val atBoundary = frameRequests.get()
            instrumentation.runOnMainSync {
                scroll.requestScrollToItem(scroll.firstVisibleItemIndex - 2)
            }
            await("The held edge resumed when the viewport could scroll again") {
                frameRequests.get() > atBoundary && !scroll.canScrollForward
            }
            assertNoAutoScrollFrames(frameRequests)
            assertEquals(initial, queue.value)
            drag.end()
            await("Drop committed while auto-scroll was suspended") { drops.get() == 1 }
            val moved = queue.value.entries
            assertTrue(moved.indexOf(initial.entries.first()) >= ids.lastIndex - 1)
            assertEquals(initial.entries.drop(1), moved.filterNot { it.id == initial.entries.first().id })
        }
    }

    fun testPlaylistDropAutoScrollsAndDoneKeepsTheOrder() {
        val ids = List(28) { "Track $it" }
        val playlist = SavedPlaylist("test", "Test playlist", ids)
        val library = mutableStateOf(PlaylistLibrary(custom = listOf(playlist)))
        val drops = AtomicInteger()
        val frameRequests = AtomicInteger()
        withPane(frameRequests) { grid, inactivity ->
            PlaylistsPane(grid, playlist.id, library.value, tracks(ids).associateBy { it.id }, ids.first(), true, inactivity,
                { library.value = it },
                { id, track, target ->
                    drops.incrementAndGet()
                    library.value = library.value.movePlaylistTrack(id, track, target)
                }, {}, {}, { _, _, _ -> }, {})
        }.use { pane ->
            awaitNode("PLAYLISTS")
            val normalRowCenter = pane.y(366)
            await("Playing track indicator before editing") { pane.hasPlayIndicator(normalRowCenter) }
            val press = Touch(pane.x(250), normalRowCenter)
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 100)
            press.end()
            click("Reorder")
            val done = awaitNode("Done")
            val pill = Rect().also { (if (done.isClickable) done else done.parent).getBoundsInScreen(it) }
            assertEquals("Done must be centered in the playlist pane", pane.x(500), pill.exactCenterX(), 1f)
            assertEquals("Done must use the position below a browser subtitle", pane.y(352), pill.exactCenterY(), 1f)
            assertEquals("Done must use the narrower pill width", pane.x(632) - pane.x(368), pill.width().toFloat(), 1f)
            assertTrue("Done must be between the playlist name and the tracks",
                pill.top >= requireNotNull(bounds("TEST PLAYLIST")).bottom &&
                    pill.bottom <= requireNotNull(bounds("Track 0")).top)
            val start = pane.y(469)
            await("Playing track indicator in Reorder mode") { pane.hasPlayIndicator(start) }
            val drag = Touch(pane.x(107), start)
            val lifted = start + pane.y(100) - pane.y(0)
            drag.move(lifted)
            // Send a stationary sample after the initial movement so input resampling settles.
            SystemClock.sleep(40)
            drag.move(lifted)
            await("Play indicator follows the lifted track") { pane.hasPlayIndicator(lifted) }
            assertNoAutoScrollFrames(frameRequests)
            drag.move(pane.y(998))
            await("Stationary edge requested frames") { frameRequests.get() > 1 }
            await { bounds("Track 16") != null }
            drag.move(pane.y(650))
            assertNoAutoScrollFrames(frameRequests)
            assertEquals(ids, library.value.trackIds(playlist.id))
            drag.end()
            await { drops.get() == 1 }
            val moved = library.value.trackIds(playlist.id)
            assertTrue(moved.indexOf("Track 0") >= 12)
            assertEquals(ids.drop(1), moved.filterNot { it == "Track 0" })
            click("Done")
            await { findNode("Done") == null }
            assertEquals(moved, library.value.trackIds(playlist.id))
        }
    }

    private fun assertNoAutoScrollFrames(frameRequests: AtomicInteger) {
        // Let input resampling and any frame already requested settle before counting.
        SystemClock.sleep(150)
        val before = frameRequests.get()
        SystemClock.sleep(300)
        assertEquals("Auto-scroll requested frames during a settled hold", before, frameRequests.get())
    }

    private fun tracks(ids: List<String>) = ids.map { TrackMenuEntry(it, "Artist", "Album") }

    private inner class Touch(private val x: Float, private var y: Float) {
        private val down = SystemClock.uptimeMillis()

        init { send(MotionEvent.ACTION_DOWN) }

        fun move(nextY: Float) {
            y = nextY
            send(MotionEvent.ACTION_MOVE)
        }

        fun end(cancel: Boolean = false) = send(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP)

        private fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try { instrumentation.sendPointerSync(event) }
            finally { event.recycle() }
        }
    }

    private inner class Pane(private val activity: MainActivity, private val view: View) : AutoCloseable {
        private val origin = IntArray(2).also(view::getLocationOnScreen)
        private val scale = minOf(view.width / 2000f, view.height / 1236f)
        fun x(gridX: Int) = origin[0] + (view.width / 2f - 1000f * scale) / 2f + gridX * scale
        fun y(gridY: Int) = origin[1] + (view.height - 1236f * scale) / 2f + gridY * scale
        fun hasPlayIndicator(y: Float): Boolean {
            val image = instrumentation.uiAutomation.takeScreenshot() ?: return false
            return try {
                image.getPixel(x(760).toInt(), y.toInt()) == android.graphics.Color.WHITE &&
                    image.getPixel(x(803).toInt(), y.toInt()) == android.graphics.Color.BLACK
            } finally {
                image.recycle()
            }
        }

        override fun close() = instrumentation.runOnMainSync { activity.finish() }
    }

    private fun withPane(
        frameRequests: AtomicInteger,
        content: @Composable (PlayerGrid, BrowsingReturnInactivity) -> Unit
    ): Pane {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
        ) as MainActivity
        await("Test activity gained focus") { activity.hasWindowFocus() }
        lateinit var view: View
        instrumentation.runOnMainSync {
            activity.setContent {
                val scope = rememberCoroutineScope()
                val inactivity = remember { BrowsingReturnInactivity(scope) {} }
                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val grid = PlayerGrid(maxWidth.value / 2f, maxHeight.value)
                    CompositionLocalProvider(LocalReorderFrameObserver provides { frameRequests.incrementAndGet() }) {
                        content(grid, inactivity)
                    }
                }
            }
            view = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        }
        await("Test pane was laid out") { view.width > 0 }
        return Pane(activity, view)
    }

    private fun click(label: String) {
        await("Could not click $label") {
            generateSequence(findNode(label)) { it.parent }
                .firstOrNull { it.isClickable }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun awaitBounds(label: String) = Rect().also(awaitNode(label)::getBoundsInScreen)
    private fun bounds(label: String) = findNode(label)?.let { Rect().also(it::getBoundsInScreen) }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        var result: AccessibilityNodeInfo? = null
        await("Missing node $label") { findNode(label).also { result = it } != null }
        return requireNotNull(result)
    }

    private fun await(message: String = "Condition did not become true", condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private fun findNode(label: String): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, label) }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        val text = node.text?.toString()
        if (node.contentDescription?.toString() == label || text == label ||
            text?.startsWith("$label,") == true || text?.startsWith("$label\n") == true
        ) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { find(it, label) }?.let { return it }
        }
        return null
    }
}
