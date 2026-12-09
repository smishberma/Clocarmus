package com.example.clocarmus.ui.player

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.ComposeView
import com.example.clocarmus.MainActivity

@Suppress("DEPRECATION")
class MenuNavigationTest : InstrumentationTestCase() {
    fun testSettingsStaysInTheHeaderAndBackReturnsToTheSelectedMenuPage() = withPlayer {
        val firstPageGear = bounds(awaitNode("Settings"))
        assertTrue(firstPageGear.bottom < bounds(awaitNode("All tracks")).top)
        assertTrue(firstPageGear.left > bounds(awaitNode("Back")).right)
        assertTrue(awaitNode("Menu page 1").isSelected)
        click("Settings")
        awaitNode("SETTINGS")
        click("Back")
        awaitNode("All tracks")

        click("Menu page 2")
        awaitNode("Folders")
        assertTrue(awaitNode("Menu page 2").isSelected)
        assertEquals(firstPageGear, bounds(awaitNode("Settings")))
        click("Settings")
        awaitNode("SETTINGS")
        click("Back")
        awaitNode("Folders")
        assertTrue(awaitNode("Menu page 2").isSelected)
    }

    fun testHoldingSettingsBackReturnsToPlayerBeforeRelease() = withPlayer {
        click("Settings")
        awaitNode("SETTINGS")
        val back = awaitNode("Back")
        assertTrue(back.isLongClickable)
        val target = bounds(back)
        val down = SystemClock.uptimeMillis()
        sendTouch(target, down, MotionEvent.ACTION_DOWN)
        try {
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong())
            awaitNode("Menu")
        } finally {
            sendTouch(target, down, MotionEvent.ACTION_UP)
        }
        instrumentation.waitForIdleSync()
        assertNull(findNode("Settings"))
        assertNotNull(findNode("Menu"))
    }

    fun testSystemBackDismissesDrawerMenuBeforeClosingDrawer() = withPlayer(menuPreview = false) { activity ->
        instrumentation.runOnMainSync {
            activity.setContentView(ComposeView(activity).apply {
                setContent {
                    val catalog = remember {
                        DrawerCatalog().apply {
                            val icon = ImageBitmap(1, 1)
                            apps = List(13) { index ->
                                DrawerApp(ComponentName("test.drawer", "App$index"), "App $index", icon)
                            }
                        }
                    }
                    var drawerOpen by remember { mutableStateOf(true) }
                    var menuOpen by remember { mutableStateOf(false) }
                    if (drawerOpen) {
                        AppDrawer(catalog, menuOpen, { menuOpen = it }, onPopupChanged = {}) { drawerOpen = false }
                    } else {
                        BasicText("Drawer closed")
                    }
                }
            })
        }
        click("App page 2 of 2")
        awaitNode("App 12")
        click("App drawer menu")
        awaitNode("System settings")
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        assertTrue(awaitNode("App page 2 of 2").isSelected)
        awaitNode("App 12")
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitNode("Drawer closed")
    }

    private fun withPlayer(menuPreview: Boolean = true, test: (Activity) -> Unit) {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
                .putExtra("menu_preview", menuPreview)
        )
        try {
            test(activity)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun click(label: String) {
        assertTrue("Could not click $label", awaitNode(label).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun sendTouch(target: Rect, down: Long, action: Int) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
            target.exactCenterX(), target.exactCenterY(), 0)
        try {
            instrumentation.sendPointerSync(event)
        } finally {
            event.recycle()
        }
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        repeat(100) {
            findNode(label)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Screen did not expose $label")
    }

    private fun findNode(label: String): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, label) }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.contentDescription?.toString() == label || node.text?.toString() == label) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { find(it, label) }?.let { return it }
        }
        return null
    }
}
