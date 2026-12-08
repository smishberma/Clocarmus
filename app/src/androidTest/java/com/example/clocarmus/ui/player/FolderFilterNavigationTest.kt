package com.example.clocarmus.ui.player

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.clocarmus.MainActivity

@Suppress("DEPRECATION")
class FolderFilterNavigationTest : InstrumentationTestCase() {
    fun testNotificationOpensFilterAndRestoresIdleBellAfterDisabling() {
        withFilterPreview(active = true) {
            click("Filter")
            awaitNode("Deselect all")
            click("Enable")
            back()
            assertIdleBell()
        }
    }

    fun testIdleBellHasNoClickActionAndMenuStillOpensFilter() {
        withFilterPreview(active = false) {
            assertIdleBell()
            click("Menu")
            click("Menu page 2")
            click("Filter")
            awaitNode("Deselect all")
            back()
            awaitNode("Folders")
        }
    }

    fun testActiveFilterIndicatorIsAbsentFromBrowserSettingsAndTrackInfo() {
        withFilterPreview(active = true) {
            awaitNode("Filter")
            click("Track info")
            awaitNode("TRACK INFO")
            assertNoIndicator()
            back()

            click("Menu")
            click("All tracks")
            awaitNode("ALL TRACKS")
            assertNoIndicator()
            back()

            click("Settings")
            awaitNode("SETTINGS")
            assertNoIndicator()
        }
    }

    private fun assertIdleBell() {
        val bell = awaitNode("Notifications off")
        assertFalse(bell.isClickable)
        assertFalse(bell.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))
        val bounds = Rect().also(bell::getBoundsInScreen)
        val downTime = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        assertNotNull(findNode("Notifications off"))
        assertNull(findNode("Deselect all"))
        assertNull(findNode("Filter"))
    }

    private fun assertNoIndicator() {
        awaitNode("Pause")
        assertNull(findNode("Filter"))
        assertNull(findNode("Notifications off"))
    }

    private fun withFilterPreview(active: Boolean, test: () -> Unit) {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
                .putExtra("filter_preview", if (active) "active" else "")
        )
        try {
            test()
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun back() = instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = awaitNode(label)
        while (node != null && !node.isClickable) node = node.parent
        assertTrue("Could not click $label", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        repeat(100) {
            findNode(label)?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("Screen did not expose $label")
    }

    private fun findNode(label: String): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, label) }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { find(it, label) }?.let { return it }
        }
        return null
    }
}
