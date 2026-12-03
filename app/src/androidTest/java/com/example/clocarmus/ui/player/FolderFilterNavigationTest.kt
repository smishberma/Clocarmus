package com.example.clocarmus.ui.player

import android.content.Intent
import android.test.InstrumentationTestCase
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.clocarmus.MainActivity

@Suppress("DEPRECATION")
class FolderFilterNavigationTest : InstrumentationTestCase() {
    fun testShortcutReturnsToQueueAndHidesWhenDisabled() {
        withFilterPreview(queue = true) {
            awaitNode("QUEUE")
            click("Filter")
            awaitNode("Deselect all")
            click("Filter")
            awaitNode("Deselect all")
            back()
            awaitNode("QUEUE")

            click("Filter")
            click("Enable")
            back()
            awaitNode("QUEUE")
            assertNull(instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, "Filter") })
        }
    }

    fun testShortcutReturnsToTrackInfo() {
        withFilterPreview(queue = false) {
            click("Track info")
            awaitNode("TRACK INFO")
            click("Filter")
            awaitNode("Deselect all")
            back()
            awaitNode("TRACK INFO")
        }
    }

    private fun withFilterPreview(queue: Boolean, test: () -> Unit) {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
                .putExtra("filter_preview", "active")
                .putExtra("queue_preview", queue)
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
            val root = instrumentation.uiAutomation.rootInActiveWindow
            root?.let { find(it, label) }?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("Screen did not expose $label")
    }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { find(it, label) }?.let { return it }
        }
        return null
    }
}
