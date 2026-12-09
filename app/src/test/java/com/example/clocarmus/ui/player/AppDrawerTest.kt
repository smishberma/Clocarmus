package com.example.clocarmus.ui.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppDrawerTest {
    @Test fun gridAndDockPageRangesCoverEveryEntryInOrder() {
        for (capacity in listOf(DRAWER_APPS_PER_PAGE, DRAWER_PINS_PER_PAGE)) {
            for (size in 0..40) {
                val pages = drawerPageCount(size, capacity)
                val actual = (0 until pages).flatMap { drawerPageRange(it, size, capacity) }
                assertEquals((0 until size).toList(), actual)
            }
        }
    }

    @Test fun pinningBeyondSixPreservesOrderAndRepinningAppends() {
        val pins = (1..13).map { "package/$it" }
            .fold(emptyList<String>(), ::toggleDrawerPin)
        assertEquals((1..13).map { "package/$it" }, pins)
        val removed = toggleDrawerPin(pins, "package/2")
        assertEquals(pins.filterNot { it == "package/2" }, removed)
        assertEquals(removed + "package/2", toggleDrawerPin(removed, "package/2"))
    }

    @Test fun searchUsesDisplayedNameCaseInsensitiveSubstring() {
        assertEquals(true, drawerNameMatches("Android Settings", "droid SET"))
        assertEquals(true, drawerNameMatches("Maps", ""))
        assertEquals(false, drawerNameMatches("Maps", "music"))
    }

    @Test fun popupsSuspendTimeoutAndDismissalStartsFreshInterval() = runTest {
        var closes = 0
        val drawer = BrowsingReturnInactivity(backgroundScope) { closes++ }
        drawer.setActive(true); drawer.trackSelected()
        advanceTimeBy(14_999)
        drawer.setSuspended(true)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(0, closes)
        drawer.setSuspended(false)
        advanceTimeBy(14_999); runCurrent()
        assertEquals(0, closes)
        advanceTimeBy(1); runCurrent()
        assertEquals(1, closes)
    }

    @Test fun gridHoldsTwelveAppsAndDockHoldsFourPinsPerPage() {
        assertEquals(1, drawerPageCount(0, DRAWER_APPS_PER_PAGE))
        assertEquals(1, drawerPageCount(12, DRAWER_APPS_PER_PAGE))
        assertEquals(2, drawerPageCount(13, DRAWER_APPS_PER_PAGE))
        assertEquals(1, drawerPageCount(4, DRAWER_PINS_PER_PAGE))
        assertEquals(2, drawerPageCount(5, DRAWER_PINS_PER_PAGE))
        assertEquals(3, drawerPageCount(9, DRAWER_PINS_PER_PAGE))
    }

    @Test fun drawerTimeoutDoesNotArmSettingsReturnOrChangePlayerFade() = runTest {
        var closes = 0
        var navigations = 0
        val drawer = BrowsingReturnInactivity(backgroundScope) { closes++ }
        val browser = BrowsingReturnInactivity(backgroundScope) { navigations++ }
        val fade = MainPlayerInactivity(backgroundScope)
        browser.setActive(true) // Settings has cancelled the independent browser return.
        drawer.setActive(true); drawer.trackSelected()
        drawer.touch(true); browser.touch(true)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(0, closes)
        drawer.touch(false); browser.touch(false)
        advanceTimeBy(15_000); runCurrent()
        assertEquals(1, closes)
        assertEquals(0, navigations)
        assertEquals(1f, fade.opacity)
    }

    @Test fun backgroundAndCloseReopenCancelStaleDrawerTimeouts() = runTest {
        var closes = 0
        val drawer = BrowsingReturnInactivity(backgroundScope) { closes++ }
        drawer.setActive(true); drawer.trackSelected()
        advanceTimeBy(14_999)
        drawer.setActive(false) // Unrelated backgrounding retains the open drawer.
        advanceTimeBy(60_000); runCurrent()
        assertEquals(0, closes)
        drawer.setActive(true)
        advanceTimeBy(14_999); runCurrent()
        assertEquals(0, closes)
        drawer.cancel(); drawer.setActive(false) // Manual close or successful launch.
        drawer.setActive(true); drawer.trackSelected() // A new opening gets its own interval.
        advanceTimeBy(1); runCurrent()
        assertEquals(0, closes)
        advanceTimeBy(14_999); runCurrent()
        assertEquals(1, closes)
    }
}
