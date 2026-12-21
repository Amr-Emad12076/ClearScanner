package com.clearscanner.app.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DocumentFormattersTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val englishUnits = FileSizeUnits(
        bytes = "B",
        kilobytes = "KB",
        megabytes = "MB",
        gigabytes = "GB",
    )
    private val arabicUnits = FileSizeUnits(
        bytes = "ب",
        kilobytes = "ك.ب",
        megabytes = "م.ب",
        gigabytes = "ج.ب",
    )

    private fun fixedMillis(year: Int, monthOneBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            clear()
            set(year, monthOneBased - 1, day, hour, minute, 0)
        }.timeInMillis
    }

    @Test
    fun generateDocumentTitle_formatsArabicPrefixWithTimestamp() {
        val millis = fixedMillis(2026, 12, 20, 20, 45)
        val result = DocumentFormatters.generateDocumentTitle("مستند", millis, utc)
        assertEquals("مستند 2026-12-20 20-45", result)
    }

    @Test
    fun generateDocumentTitle_padsSingleDigitMonthDayHourMinute() {
        val millis = fixedMillis(2026, 1, 5, 8, 3)
        val result = DocumentFormatters.generateDocumentTitle("Document", millis, utc)
        assertEquals("Document 2026-01-05 08-03", result)
    }

    @Test
    fun generateDocumentTitle_handlesBlankPrefix() {
        val millis = fixedMillis(2026, 12, 20, 9, 15)
        val result = DocumentFormatters.generateDocumentTitle("   ", millis, utc)
        assertEquals("2026-12-20 09-15", result)
    }

    @Test
    fun generateSafePdfFileName_returnsCleanTimestampedFilename() {
        val millis = fixedMillis(2026, 12, 20, 20, 45)
        val result = DocumentFormatters.generateSafePdfFileName(millis, utc)
        assertEquals("ClearScanner_2026-12-20_20-45.pdf", result)
    }

    @Test
    fun formatFileSize_handlesBoundariesAndNegativeValues() {
        assertEquals("0 B", DocumentFormatters.formatFileSize(-42L, englishUnits))
        assertEquals("0 B", DocumentFormatters.formatFileSize(0L, englishUnits))
        assertEquals("512 B", DocumentFormatters.formatFileSize(512L, englishUnits))
        assertEquals("1023 B", DocumentFormatters.formatFileSize(1023L, englishUnits))
        assertEquals("1.0 KB", DocumentFormatters.formatFileSize(1024L, englishUnits))
        assertEquals("1.5 KB", DocumentFormatters.formatFileSize(1536L, englishUnits))
        assertEquals("1.0 MB", DocumentFormatters.formatFileSize(1024L * 1024L, englishUnits))
        assertEquals("2.5 MB", DocumentFormatters.formatFileSize((2.5 * 1024 * 1024).toLong(), englishUnits))
        assertEquals("1.2 GB", DocumentFormatters.formatFileSize((1.2 * 1024 * 1024 * 1024).toLong(), englishUnits))
    }

    @Test
    fun formatFileSize_supportsArabicUnitLabels() {
        assertEquals("512 ب", DocumentFormatters.formatFileSize(512L, arabicUnits))
        assertEquals("1.5 ك.ب", DocumentFormatters.formatFileSize(1536L, arabicUnits))
        assertEquals("2.0 م.ب", DocumentFormatters.formatFileSize(2L * 1024L * 1024L, arabicUnits))
        assertEquals("1.0 ج.ب", DocumentFormatters.formatFileSize(1024L * 1024L * 1024L, arabicUnits))
    }

    @Test
    fun formatCreationDate_formatsDeterministicallyWithExplicitLocaleAndTimeZone() {
        val millis = fixedMillis(2026, 12, 20, 20, 45)
        val result = DocumentFormatters.formatCreationDate(millis, Locale.US, utc)
        assertEquals("20 Dec 2026 • 20:45", result)
    }
}
