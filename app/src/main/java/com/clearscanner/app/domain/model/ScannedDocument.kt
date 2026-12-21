package com.clearscanner.app.domain.model

data class ScannedDocument(
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAt: Long,
)
