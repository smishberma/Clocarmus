package com.example.clocarmus.library

import org.junit.Assert.*
import org.junit.Test

class ScanDiagnosticHistoryTest {
    private fun report(id: String, added: Int) = ScanDiagnosticReport(id, added, "scanId=$id added=$added", 30000)

    @Test fun startupAndCachedRefreshNeverReplaceInitialOrLatestImport() {
        val initial = report("initial", 1470)
        val refresh = report("refresh", 0)
        val history = ScanDiagnosticHistory().retaining(report("empty-startup", 0))
            .retaining(initial).retaining(refresh)
        assertEquals(initial, history.firstImport)
        assertEquals(initial, history.latestImport)
        assertEquals(refresh, history.latestScan)
        assertTrue(history.exportText().contains("Initial import\nscanId=initial"))
        assertTrue(history.exportText().contains("Latest scan\nscanId=refresh"))
    }

    @Test fun laterImportsAndPartialRetriesRetainFirstImport() {
        val first = report("first-partial", 10)
        val next = report("retry", 1460)
        val history = ScanDiagnosticHistory().retaining(first).retaining(next).retaining(report("cached", 0))
        assertEquals(first, history.firstImport)
        assertEquals(next, history.latestImport)
        assertTrue(history.exportText().contains("Latest import\nscanId=retry"))
    }

    @Test fun emptyHistoryDoesNotInventAnImport() {
        val history = ScanDiagnosticHistory().retaining(report("empty", 0))
        assertNull(history.firstImport)
        assertNull(history.latestImport)
        assertFalse(history.exportText().contains("Initial import"))
    }
}
