package com.example.clocarmus.ui.player

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.ComposeView
import com.example.clocarmus.ClocarmusApplication
import com.example.clocarmus.MainActivity
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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

    fun testSettingsCategoryBackHierarchy() = withPlayer {
        click("Settings")
        val categories = listOf("Library", "Playback", "Screen", "Theme", "Advanced", "About")
        assertEquals(categories.indices.toList(), categories.indices.sortedBy { bounds(awaitNode(categories[it])).top })

        click("Library")
        click("Manage")
        click("Manage folders")
        assertTrue(bounds(awaitNode("Add folder")).bottom <= bounds(awaitNode("Exclusions")).top)
        assertTrue(bounds(awaitNode("Exclusions")).bottom <= bounds(awaitNode("Added folders")).top)
        click("Back")
        awaitNode("View scan status")
        systemBack()
        awaitNode("Rescan now")
        click("Back")
        click("Theme")
        listOf("Background", "Clock", "Divider").forEach { destination ->
            click(destination)
            awaitNode("$destination type")
            systemBack()
            awaitNode("Theme")
        }
        click("Back")
        click("Playback")
        awaitNode("Allow music auto-playback on start")
        click("Back")
        click("Screen")
        awaitNode("Hide 'Year' from main-player screen")
        awaitNode("Change to right-hand drive (RHD)")
        click("Back")
        click("Advanced")
        awaitNode("Open Home app options")
        awaitNode("Open app after boot")
        click("Back")
        click("About")
        val context = instrumentation.targetContext
        awaitNode("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}")
    }

    fun testSettingsShortcutDismissesAndStartsTheSameFullScanAsLibrary() = withPlayer { activity ->
        val library = (activity.application as ClocarmusApplication).library
        fun awaitScan(after: Long): Long {
            repeat(150) {
                val summary = library.state.value.summary
                if (summary.passId > after && !summary.running) return summary.passId
                SystemClock.sleep(100)
            }
            throw AssertionError("No completed scan after pass $after")
        }

        val startupPass = awaitScan(0)
        click("Settings")
        awaitNode("SETTINGS")
        val shortcut = "Settings shortcuts"
        awaitNode(shortcut)
        // The outgoing Menu still covers the pane while it fades.
        SystemClock.sleep(PLAYER_PANE_FADE_DURATION_MS.toLong())
        touch(shortcut)
        awaitNode("SHORTCUTS")
        awaitNode("Rescan now")
        assertTrue(awaitNode(shortcut).isChecked)
        assertNull(findNode("Library"))
        touch(shortcut)
        awaitNode("SETTINGS")
        awaitNode("Library")

        touch(shortcut)
        systemBack()
        awaitNode("Library")
        touch(shortcut)
        touch("Back")
        awaitNode("Library")

        touch(shortcut)
        val screen = instrumentation.targetContext.resources.displayMetrics
        touch(Rect(screen.widthPixels * 3 / 4, screen.heightPixels / 4,
            screen.widthPixels * 3 / 4 + 1, screen.heightPixels / 4 + 1))
        awaitNode("Library")

        touch(shortcut)
        touch("Rescan now")
        awaitNode("Rescan all sources")
        val shortcutPass = awaitScan(startupPass)
        click("Close")
        awaitNode("Library")

        click("Library")
        click("Rescan now")
        awaitNode("Rescan all sources")
        val libraryPass = awaitScan(shortcutPass)
        click("Close")
        click("Manage")
        click("View scan status")
        awaitNode("Rescan all sources")
        assertEquals(libraryPass, library.state.value.summary.passId)
        click("Close")
        awaitNode("View scan status")
    }

    fun testSystemBackDismissesDrawerMenuBeforeClosingDrawer() = withPlayer(menuPreview = false) { activity ->
        instrumentation.runOnMainSync {
            activity.setContentView(ComposeView(activity).apply {
                setContent {
                    val catalog = remember { DrawerCatalog() }
                    LaunchedEffect(catalog) {
                        catalog.refreshFrom {
                            val icon = ImageBitmap(1, 1)
                            List(13) { index ->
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

    fun testDrawerReusesIndexAcrossOpeningsAndPinsUntilRefresh() = withPlayer(menuPreview = false) { activity ->
        val catalog = DrawerCatalog()
        val icon = ImageBitmap(1, 1)
        val alpha = DrawerApp(ComponentName("test.drawer", "Alpha"), "Alpha", icon)
        val beta = DrawerApp(ComponentName("test.drawer", "Beta"), "Beta", icon)
        val alphaId = alpha.component.flattenToString()
        val discovered = AtomicReference(listOf(alpha, beta))
        val discoveryCalls = AtomicInteger()
        fun discoverApps(): List<DrawerApp> {
            assertFalse(Looper.myLooper() == Looper.getMainLooper())
            discoveryCalls.incrementAndGet()
            return discovered.get()
        }
        fun snapshot(): DrawerCatalogSnapshot {
            var result: DrawerCatalogSnapshot? = null
            instrumentation.runOnMainSync { result = catalog.snapshot }
            return requireNotNull(result)
        }
        fun longPress(label: String) {
            assertTrue(clickableNode(label).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        }
        instrumentation.runOnMainSync {
            catalog.loadPins(emptyList())
            activity.setContentView(ComposeView(activity).apply {
                setContent {
                    var drawerOpen by remember { mutableStateOf(true) }
                    var menuOpen by remember { mutableStateOf(false) }
                    LaunchedEffect(catalog) {
                        catalog.refreshFrom(::discoverApps)
                        for (request in catalog.refreshes) catalog.refreshFrom(::discoverApps)
                    }
                    if (drawerOpen) {
                        AppDrawer(catalog, menuOpen, { menuOpen = it }, onPopupChanged = {}) { drawerOpen = false }
                    } else {
                        BasicText("Reopen drawer", Modifier.clickable { drawerOpen = true })
                    }
                }
            })
        }

        awaitNode("Alpha")
        val original = snapshot()
        val originalIndex = original.appsById
        repeat(2) {
            click("Close app drawer")
            click("Reopen drawer")
            longPress("Alpha")
            awaitNode("App info")
            click("Pin")
            awaitNode("App drawer menu")
            longPress("Alpha")
            click("Unpin")
            awaitNode("App drawer menu")
            assertSame(original, snapshot())
            assertSame(originalIndex, snapshot().appsById)
        }
        assertEquals(1, discoveryCalls.get())

        longPress("Alpha")
        click("Pin")
        discovered.set(listOf(beta))
        click("App drawer menu")
        click("Refresh apps")
        awaitNode("App unavailable")
        val refreshed = snapshot()
        assertNotSame(originalIndex, refreshed.appsById)
        assertEquals(listOf(beta), refreshed.apps)
        assertNull(refreshed.appsById[alphaId])
        assertEquals(2, discoveryCalls.get())
        longPress("App unavailable")
        awaitNode("Unpin")
        assertNull(findNode("App info"))
    }

    private fun withPlayer(menuPreview: Boolean = true, test: (Activity) -> Unit) {
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("reference_preview", true)
                .putExtra("menu_preview", menuPreview)
        )
        try {
            // If Android activates Clocarmus as Home during launch, enter through the player.
            if (menuPreview && awaitNode("Settings", "Menu").contentDescription?.toString() == "Menu") {
                click("Menu")
            }
            test(activity)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun click(label: String) {
        assertTrue("Could not click $label", clickableNode(label).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun clickableNode(label: String): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = awaitNode(label)
        while (node != null && !node.isClickable) node = node.parent
        return node ?: throw AssertionError("No clickable node for $label")
    }

    private fun systemBack() = instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

    private fun touch(label: String) = touch(bounds(clickableNode(label)))

    private fun touch(target: Rect) {
        val down = SystemClock.uptimeMillis()
        sendTouch(target, down, MotionEvent.ACTION_DOWN)
        sendTouch(target, down, MotionEvent.ACTION_UP)
        instrumentation.waitForIdleSync()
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

    private fun awaitNode(vararg labels: String): AccessibilityNodeInfo {
        repeat(150) {
            labels.firstNotNullOfOrNull(::findNode)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Screen did not expose ${labels.joinToString(" or ")}")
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
