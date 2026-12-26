package com.example.clocarmus.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerScrollbarTest {
    @Test fun pillUsesTheVisibleFractionForShortAndMediumLists() {
        assertEquals(560f, scrollbarPillLength(700f, 700, 175, 88f))
        assertEquals(350f, scrollbarPillLength(700f, 700, 700, 88f))
    }

    @Test fun pillKeepsADraggableMinimumForLongLists() {
        assertEquals(88f, scrollbarPillLength(700f, 700, 100_000, 88f))
    }

    @Test fun pillIsHiddenUntilContentOverflows() {
        assertEquals(0f, scrollbarPillLength(700f, 700, 0, 88f))
        assertEquals(0f, scrollbarPillLength(700f, 0, Int.MAX_VALUE, 88f))
    }

    @Test fun slightOverflowStillLeavesTravelToBothEnds() {
        val track = 700f
        val travel = track - scrollbarPillLength(track, 700, 1, 88f)
        assertEquals(1f, travel)
        assertEquals(0f, fastScrollFraction(0f, travel))
        assertEquals(1f, fastScrollFraction(travel, travel))
    }
}
