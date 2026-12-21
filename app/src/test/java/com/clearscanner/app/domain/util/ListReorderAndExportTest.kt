package com.clearscanner.app.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ListReorderAndExportTest {

    @Test
    fun moveItemInList_movesForwardAndBackward() {
        val original = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "C", "A", "D"), moveItemInList(original, fromIndex = 0, toIndex = 2))
        assertEquals(listOf("A", "D", "B", "C"), moveItemInList(original, fromIndex = 3, toIndex = 1))
        assertEquals(listOf("B", "A", "C", "D"), moveItemInList(original, fromIndex = 1, toIndex = 0))
    }

    @Test
    fun moveItemInList_leavesListUnchangedOnInvalidOrNoOpIndices() {
        val original = listOf("A", "B", "C")
        assertEquals(original, moveItemInList(original, 1, 1))
        assertEquals(original, moveItemInList(original, -1, 1))
        assertEquals(original, moveItemInList(original, 1, 5))
        assertEquals(listOf("Only"), moveItemInList(listOf("Only"), 0, 0))
    }

    @Test
    fun sanitizeExportFileName_cleansIllegalCharactersAndAppendsPdf() {
        assertEquals("فاتورة شركة النور.pdf", sanitizeExportFileName("فاتورة شركة النور"))
        assertEquals("invoice_2026_12.pdf", sanitizeExportFileName("invoice:2026/12"))
        assertEquals("report.pdf", sanitizeExportFileName("report.pdf"))
        assertEquals("ClearScanner.pdf", sanitizeExportFileName("   ///...  "))
        assertEquals("Contract 2026.pdf", sanitizeExportFileName("  Contract   2026.  "))
    }
}
