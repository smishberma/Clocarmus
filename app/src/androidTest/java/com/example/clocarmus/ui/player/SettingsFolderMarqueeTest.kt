package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.clocarmus.MainActivity
import com.example.clocarmus.ui.startup.OnboardingFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

@Suppress("DEPRECATION")
class SettingsFolderMarqueeTest : InstrumentationTestCase() {
    fun testBothLabelsStopOutsideViewportAndAnimateAgainOnReturn() {
        val overflowing = OnboardingFolder(
            "content://test/long",
            "A long folder name with distinct words ".repeat(8),
            "USB storage / music / albums with long paths / ".repeat(8),
        )
        val folders = List(8) { OnboardingFolder("content://test/$it", "Folder $it", "USB storage") }
            .toMutableList().apply { add(4, overflowing) }
        val scroll = LazyListState()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
        ) as MainActivity

        try {
            var gapPx = 0
            instrumentation.runOnMainSync {
                // Mount the production list without the clock, playback or navigation animations.
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                        val grid = PlayerGrid(maxWidth.value / 2, maxHeight.value)
                        val density = LocalDensity.current
                        gapPx = with(density) { (24f * grid.scale).dp.roundToPx() }
                        SettingsFolderList(grid, scroll, folders, true, {}, {}, {}, {}, {}, {})
                    }
                }
            }
            instrumentation.waitForIdleSync()
            val index = 1 + folders.indexOf(overflowing) // The controls and heading occupy the first item.
            fun scrollTo(offset: Int) =
                runBlocking { withContext(Dispatchers.Main) { scroll.scrollToItem(index, offset) } }
            val labels = listOf(overflowing.name, overflowing.location)
            scrollTo(0)
            assertLabelsMove(labels)

            val itemSize = scroll.layoutInfo.visibleItemsInfo.single { it.key == overflowing.uri }.size
            scrollTo(itemSize - gapPx)
            // Only the trailing gap intersects the viewport, keeping the item's composition around.
            val retained = scroll.layoutInfo.visibleItemsInfo.single { it.key == overflowing.uri }
            assertEquals(scroll.layoutInfo.viewportStartOffset, retained.offset + retained.size - gapPx)
            assertNoIdleFrames()

            val viewportEnd = scroll.layoutInfo.viewportEndOffset
            scrollTo(-(viewportEnd - itemSize * 2 / 3))
            val partial = scroll.layoutInfo.visibleItemsInfo.single { it.key == overflowing.uri }
            assertTrue(partial.offset < viewportEnd && partial.offset + partial.size - gapPx > viewportEnd)
            assertLabelsMove(labels)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun assertLabelsMove(labels: List<String>) {
        val bounds = labels.map(::awaitLabelBounds)
        var previous = captureLabels(bounds)
        val moved = BooleanArray(labels.size)
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (!moved.all { it } && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(150)
            val current = captureLabels(bounds)
            for (index in moved.indices) {
                moved[index] = moved[index] || !current[index].contentEquals(previous[index])
            }
            previous = current
        }
        assertTrue("Folder name did not animate", moved[0])
        assertTrue("Folder location did not animate", moved[1])
    }

    private fun awaitLabelBounds(label: String): Rect {
        fun find(node: AccessibilityNodeInfo): Rect? {
            if (node.text?.toString() == label) return Rect().also(node::getBoundsInScreen)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(::find)?.let { return it }
            }
            return null
        }
        repeat(50) {
            instrumentation.uiAutomation.rootInActiveWindow?.let(::find)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Folder label did not appear")
    }

    private fun captureLabels(bounds: List<Rect>): List<IntArray> {
        val screenshot: Bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            return bounds.map { label ->
                val rect = Rect(label)
                assertTrue(rect.intersect(0, 0, screenshot.width, screenshot.height))
                IntArray(rect.width() * rect.height()).also {
                    screenshot.getPixels(it, 0, rect.width(), rect.left, rect.top, rect.width(), rect.height())
                }
            }
        } finally {
            screenshot.recycle()
        }
    }

    private fun assertNoIdleFrames() {
        val packageName = instrumentation.targetContext.packageName
        SystemClock.sleep(3_500)
        shell("dumpsys gfxinfo $packageName reset")
        val start = SystemClock.elapsedRealtime()
        SystemClock.sleep(5_000)
        val report = shell("dumpsys gfxinfo $packageName")
        val frames = requireNotNull(Regex("Total frames rendered: (\\d+)").find(report)) { report }
            .groupValues[1].toInt()
        Log.i("SettingsFolderMarqueeTest", "Hidden folder labels: $frames frames in ${SystemClock.elapsedRealtime() - start} ms")
        assertEquals("Hidden marquees must not keep the isolated list drawing", 0, frames)
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
}
