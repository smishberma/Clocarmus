package com.example.clocarmus.ui.player

import android.test.InstrumentationTestCase
import com.example.clocarmus.ClocarmusApplication
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@Suppress("DEPRECATION")
class GradientPanelArtworkTest : InstrumentationTestCase() {
    fun testReopenedPanelsShareTheDecodedArtwork() = runBlocking {
        val application = instrumentation.targetContext.applicationContext as ClocarmusApplication
        // Each first() call models a panel whose subscription ends after reading the artwork.
        val firstPanel = withTimeout(5_000) { application.gradientPanelArtwork.filterNotNull().first() }
        assertEquals(893, firstPanel.width)
        assertEquals(759, firstPanel.height)
        assertSame(firstPanel, application.gradientPanelArtwork.value)
        val reopenedPanel = withTimeout(5_000) { application.gradientPanelArtwork.filterNotNull().first() }
        assertSame(firstPanel, reopenedPanel)
    }
}
