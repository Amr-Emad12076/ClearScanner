package com.clearscanner.app.domain.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class FileSizeUnits(
    val bytes: String,
    val kilobytes: String,
    val megabytes: String,
    val gigabytes: String,
)

object DocumentFormatters {
    private const val BYTES_PER_KB = 1024.0
    private const val BYTES_PER_MB = BYTES_PER_KB * 1024.0
    private const val BYTES_PER_GB = BYTES_PER_MB * 1024.0

    fun generateDocumentTitle(
        prefix: String,
        createdAtMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).apply {
            this.timeZone = timeZone
        }
        val cleanPrefix = prefix.trim()
        val timestamp = formatter.format(Date(createdAtMillis))
        return if (cleanPrefix.isEmpty()) timestamp else "$cleanPrefix $timestamp"
    }

    fun generateSafePdfFileName(
        createdAtMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).apply {
            this.timeZone = timeZone
        }
        return "ClearScanner_${formatter.format(Date(createdAtMillis))}.pdf"
    }

    fun formatFileSize(bytes: Long, units: FileSizeUnits): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        return when {
            safeBytes < 1024L -> "$safeBytes ${units.bytes}"
            safeBytes < 1024L * 1024L -> String.format(
                Locale.US,
                "%.1f %s",
                safeBytes / BYTES_PER_KB,
                units.kilobytes,
            )
            safeBytes < 1024L * 1024L * 1024L -> String.format(
                Locale.US,
                "%.1f %s",
                safeBytes / BYTES_PER_MB,
                units.megabytes,
            )
            else -> String.format(
                Locale.US,
                "%.1f %s",
                safeBytes / BYTES_PER_GB,
                units.gigabytes,
            )
        }
    }

    fun formatCreationDate(
        createdAtMillis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val formatter = SimpleDateFormat("dd MMM yyyy • HH:mm", locale).apply {
            this.timeZone = timeZone
        }
        return formatter.format(Date(createdAtMillis))
    }
}
