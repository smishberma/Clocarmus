package com.example.clocarmus.ui.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

@OptIn(ExperimentalCoroutinesApi::class)
class AppDrawerTest {
    @Test fun dockArtworkHasTransparentCornersAndAnOpaqueCenter() {
        val dock = ImageIO.read(File("src/main/res/drawable-nodpi/drawer_dock_panel.png"))
        for (x in listOf(0, dock.width - 1)) {
            for (y in listOf(0, dock.height - 1)) {
                assertEquals(0, dock.getRGB(x, y) ushr 24)
            }
        }
        assertEquals(255, dock.getRGB(dock.width / 2, dock.height / 2) ushr 24)
    }

    @Test fun dockTargetUsesTheNearestSlotAndClampsToTheCurrentPage() {
        assertEquals(0, dockReorderTarget(0, 225f, 9))
        assertEquals(1, dockReorderTarget(0, 226f, 9))
        assertEquals(1, dockReorderTarget(0, 439f, 9))
        assertEquals(2, dockReorderTarget(0, 440f, 9))
        assertEquals(7, dockReorderTarget(1, 860f, 9))
        assertEquals(8, dockReorderTarget(2, 860f, 9))
        assertEquals(0, dockReorderTarget(0, 0f, 9))
    }

    @Test fun savingDraftKeepsUnavailableIdentitiesAndReconcilesPinChangesDuringEditing() {
        val initial = (1..9).map { "package/$it" }
        val catalog = DrawerCatalog().apply { loadPins(initial) }
        val draft = movedRowPreview(initial, 0, 8)
        assertEquals(initial, catalog.pins)
        assertTrue(catalog.pinWrites.tryReceive().isFailure)

        catalog.unpin("package/3")
        catalog.togglePin("package/new")
        catalog.savePinOrder(draft)

        val expected = draft - "package/3" + "package/new"
        assertEquals(expected, catalog.pins)
        assertEquals(expected, catalog.pinWrites.tryReceive().getOrThrow())
    }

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

    @Test fun unavailablePinsKeepTheirSlotsAndPagesUntilTheyResolveAgain() {
        val pins = (1..5).map { "package/$it" }
        val available = pins.associateWith { "App $it" }
        val missing = pins[1]

        val mixed = resolveDrawerPins(pins, available - missing)
        assertEquals(pins, mixed.map { it.identity })
        assertEquals(null, mixed[1].app)
        assertEquals(2, drawerPageCount(mixed.size, DRAWER_PINS_PER_PAGE))
        assertEquals(pins.last(), mixed[drawerPageRange(1, mixed.size, DRAWER_PINS_PER_PAGE).first].identity)

        val unavailable = resolveDrawerPins(pins, emptyMap<String, String>())
        assertEquals(pins.map { DrawerPin<String>(it, null) }, unavailable)
        assertEquals(2, drawerPageCount(unavailable.size, DRAWER_PINS_PER_PAGE))

        val restored = resolveDrawerPins(pins, available)
        assertEquals(pins, restored.map { it.identity })
        assertEquals(available[missing], restored[1].app)
    }

    @Test fun unpinningAnUnavailableAppRemovesOnlyItsSavedComponent() {
        val catalog = DrawerCatalog().apply {
            loadPins(listOf("package/first", "package/missing", "package/last"))
        }

        catalog.unpin("package/missing")
        catalog.unpin("package/missing")

        assertEquals(listOf("package/first", "package/last"), catalog.pins)
        assertEquals(catalog.pins, catalog.pinWrites.tryReceive().getOrThrow())
    }

    @Test fun failedAndCancelledRefreshesKeepTheLastSnapshot() = runTest {
        val catalog = DrawerCatalog()
        catalog.refreshFrom { emptyList() }
        val original = requireNotNull(catalog.snapshot)

        for (failure in listOf(IllegalStateException("Discovery failed"), CancellationException())) {
            val thrown = runCatching { catalog.refreshFrom { throw failure } }.exceptionOrNull()
            assertEquals(failure.javaClass, thrown?.javaClass)
            assertSame(original, catalog.snapshot)
            assertFalse(catalog.refreshing)
        }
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
