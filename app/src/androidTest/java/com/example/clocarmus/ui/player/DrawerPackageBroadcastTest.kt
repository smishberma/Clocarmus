package com.example.clocarmus.ui.player

import android.content.Intent
import android.net.Uri
import android.test.InstrumentationTestCase

@Suppress("DEPRECATION")
class DrawerPackageBroadcastTest : InstrumentationTestCase() {
    private val removedPackage = "example.removed"
    private val otherPin = "example.removed.extra/.Main"
    private val savedPins = listOf("$removedPackage/.Main", otherPin, "$removedPackage/.Other")

    fun testFullRemovalPrunesPackagePinsWithoutAnotherRefresh() {
        val catalog = DrawerCatalog().apply { loadPins(savedPins) }

        catalog.onPackageBroadcast(packageIntent(Intent.ACTION_PACKAGE_REMOVED))
        // Consume the request before delivering the next broadcast so conflation cannot hide a duplicate.
        assertTrue(catalog.refreshes.tryReceive().isSuccess)
        assertEquals(savedPins, catalog.pins)
        assertTrue(catalog.pinWrites.tryReceive().isFailure)

        catalog.onPackageBroadcast(packageIntent(Intent.ACTION_PACKAGE_FULLY_REMOVED))
        assertTrue("Full removal must not queue a second scan", catalog.refreshes.tryReceive().isFailure)
        assertEquals(listOf(otherPin), catalog.pins)
        assertEquals(listOf(otherPin), catalog.pinWrites.tryReceive().getOrThrow())
    }

    fun testFullRemovalBeforePinsLoadPrunesSavedPinsWhenTheyArrive() {
        val catalog = DrawerCatalog()
        catalog.onPackageBroadcast(packageIntent(Intent.ACTION_PACKAGE_FULLY_REMOVED))
        assertTrue(catalog.refreshes.tryReceive().isFailure)
        assertTrue(catalog.pinWrites.tryReceive().isFailure)

        catalog.loadPins(savedPins)
        assertEquals(listOf(otherPin), catalog.pins)
        assertEquals(listOf(otherPin), catalog.pinWrites.tryReceive().getOrThrow())
    }

    fun testReplacementRefreshesWithoutPruningPins() {
        val catalog = DrawerCatalog().apply { loadPins(savedPins) }
        for (action in listOf(Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_ADDED)) {
            catalog.onPackageBroadcast(packageIntent(action).putExtra(Intent.EXTRA_REPLACING, true))
            assertTrue(catalog.refreshes.tryReceive().isSuccess)
            assertEquals(savedPins, catalog.pins)
            assertTrue(catalog.pinWrites.tryReceive().isFailure)
        }
    }

    private fun packageIntent(action: String) =
        Intent(action, Uri.fromParts("package", removedPackage, null))
}
