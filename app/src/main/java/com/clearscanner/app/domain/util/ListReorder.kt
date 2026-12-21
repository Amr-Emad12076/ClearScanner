package com.clearscanner.app.domain.util

/**
 * Pure-Kotlin list reorder helper used for multi-page session reordering.
 */
fun <T> moveItemInList(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (items.size <= 1 || fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) {
        return items
    }
    val mutable = items.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

/**
 * Produces a filesystem-safe PDF display name for MediaStore Downloads export.
 */
fun sanitizeExportFileName(title: String, fallbackBase: String = "ClearScanner"): String {
    val illegalChars = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")
    val cleaned = title
        .replace(illegalChars, "_")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('.')

    val base = if (cleaned.isEmpty()) fallbackBase else cleaned
    return if (base.lowercase().endsWith(".pdf")) base else "$base.pdf"
}
