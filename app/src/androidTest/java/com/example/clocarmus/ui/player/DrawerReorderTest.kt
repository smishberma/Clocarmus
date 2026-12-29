package com.example.clocarmus.ui.player

import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.example.clocarmus.MainActivity
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("DEPRECATION")
class DrawerReorderTest : InstrumentationTestCase() {
    fun testNinePinDraftCanBeCancelledOrSavedWithoutChangingTheAppGrid() {
        val apps = (1..9).map { number ->
            DrawerApp(ComponentName("example.pin", "App$number"), "App $number", ImageBitmap(32, 32))
        }
        val initial = apps.map { it.component.flattenToString() }
        val catalog = DrawerCatalog().apply {
            loadPins(initial)
            runBlocking { refreshFrom { apps.dropLast(1) } }
        }
        val suspended = AtomicBoolean()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    var menu by remember { mutableStateOf(false) }
                    AppDrawer(catalog, menu, { menu = it }, suspended::set) { activity.finish() }
                }
            }
            val gridBefore = apps.dropLast(1).map { bounds(it.label, text = true) }
            val first = bounds("App 1")
            val second = bounds("App 2")
            val pitch = second.exactCenterX() - first.exactCenterX()
            val rightEdge = first.exactCenterX() + pitch * 3.35f
            val leftEdge = first.exactCenterX() - pitch * .45f

            fun isInFirstSlot(label: String): Boolean {
                val node = findNode(label) ?: return false
                val actual = Rect().also(node::getBoundsInScreen)
                return kotlin.math.abs(actual.exactCenterX() - first.exactCenterX()) < 2f
            }

            longPress(gridBefore.first())
            awaitNode("Unpin", text = true)
            assertNull(findNode("Drag and drop", text = true))
            click("CLOSE", text = true)

            fun edit(onOpenOptions: () -> Unit) {
                onOpenOptions()
                click("Drag and drop", text = true)
                awaitNode("Done", text = true)
                assertTrue(suspended.get())
                assertNull(findNode("App drawer menu"))
                assertNull(findNode("Search apps"))
            }

            fun moveAcrossDock(label: String, edge: Float, targetPage: Int) {
                val start = bounds(label)
                val drag = Touch(start.exactCenterX(), start.exactCenterY())
                val pageLabel = "Dock page $targetPage of 3"
                try {
                    drag.move(edge)
                    await("Held drag reached dock page $targetPage") {
                        findNode(pageLabel)?.isSelected == true
                    }
                } finally {
                    drag.end()
                }
                await("$label settled into the first slot on page $targetPage") {
                    val page = findNode(pageLabel)
                    page?.isSelected == true && page.isEnabled && isInFirstSlot(label)
                }
            }

            edit { longPress(bounds("App 1")) }
            val appThreeX = bounds("App 3").exactCenterX()
            val drag = Touch(second.exactCenterX(), second.exactCenterY())
            try {
                drag.move(second.exactCenterX() + pitch * .40f)
                await("App 3 made room before App 2 reached the slot midpoint") {
                    val shift = appThreeX - bounds("App 3").exactCenterX()
                    shift in (pitch * .15f)..(pitch * .90f)
                }
                assertEquals(initial, catalog.pins)
                drag.move(second.exactCenterX())
                await("App 3 slid back while the drag was still held") {
                    kotlin.math.abs(bounds("App 3").exactCenterX() - appThreeX) < 3f
                }
                drag.move(second.exactCenterX() + pitch * .65f)
            } finally {
                drag.end()
            }
            await("First drop moved App 2 into the nearest slot") {
                findNode("Dock page 1 of 3")?.isEnabled == true &&
                    bounds("App 2").centerX() > bounds("App 3").centerX()
            }
            dragBetween("App 2", "App 3", extraX = -pitch * .15f)
            await("Second drop restored App 2") { bounds("App 2").centerX() < bounds("App 3").centerX() }
            moveAcrossDock("App 1", rightEdge, 3)
            click("Close app drawer")
            awaitNode("Search apps")
            assertFalse(suspended.get())
            assertTrue(catalog.pinWrites.tryReceive().isFailure)
            assertEquals(initial, catalog.pins)

            edit { openDockOptions(APP_UNAVAILABLE) }
            moveAcrossDock(APP_UNAVAILABLE, leftEdge, 1)
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            awaitNode("Search apps")
            assertFalse(suspended.get())
            assertTrue(catalog.pinWrites.tryReceive().isFailure)
            assertEquals(initial, catalog.pins)

            edit { openDockOptions("App 1") }
            moveAcrossDock("App 1", rightEdge, 3)
            click("Done", text = true)
            awaitNode("Search apps")
            assertFalse(suspended.get())
            assertEquals(initial.drop(1) + initial.first(), catalog.pins)
            assertEquals(catalog.pins, catalog.pinWrites.tryReceive().getOrThrow())
            assertEquals(gridBefore, apps.dropLast(1).map { bounds(it.label, text = true) })
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun longPress(bounds: Rect) {
        val touch = Touch(bounds.exactCenterX(), bounds.exactCenterY())
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 100)
        touch.end()
    }

    private fun dragBetween(from: String, to: String, extraX: Float) {
        val start = bounds(from)
        val touch = Touch(start.exactCenterX(), start.exactCenterY())
        touch.move(bounds(to).exactCenterX() + extraX)
        touch.end()
        SystemClock.sleep(280)
    }

    private inner class Touch(private var x: Float, private val y: Float) {
        private val down = SystemClock.uptimeMillis()

        init { send(MotionEvent.ACTION_DOWN) }

        fun move(nextX: Float) {
            x = nextX
            send(MotionEvent.ACTION_MOVE)
        }

        fun end() = send(MotionEvent.ACTION_UP)

        private fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try { instrumentation.sendPointerSync(event) }
            finally { event.recycle() }
        }
    }

    private fun bounds(label: String, text: Boolean = false): Rect =
        Rect().also(awaitNode(label, text)::getBoundsInScreen)

    private fun click(label: String, text: Boolean = false) {
        val node = awaitNode(label, text)
        val button = generateSequence(node) { it.parent }.first { it.isClickable }
        assertTrue("Could not click $label", button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun openDockOptions(label: String) {
        val button = generateSequence(awaitNode(label)) { it.parent }.first { it.isLongClickable }
        assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
    }

    private fun awaitNode(label: String, text: Boolean = false): AccessibilityNodeInfo {
        var result: AccessibilityNodeInfo? = null
        await("Missing $label") { findNode(label, text).also { result = it } != null }
        return requireNotNull(result)
    }

    private fun findNode(label: String, text: Boolean = false): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            val value = if (text) node.text else node.contentDescription
            if (value?.toString() == label) return node
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { find(it) }?.let { return it }
            }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let { find(it) }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(25)
        }
        fail(message)
    }
}
