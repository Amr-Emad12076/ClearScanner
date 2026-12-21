package com.clearscanner.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.clearscanner.app.domain.model.ScannedDocument

@Entity(tableName = "scanned_documents")
data class ScannedDocumentEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAt: Long,
)

fun ScannedDocumentEntity.toDomain(): ScannedDocument = ScannedDocument(
    id = id,
    title = title,
    pdfPath = pdfPath,
    thumbnailPath = thumbnailPath,
    pageCount = pageCount,
    fileSizeBytes = fileSizeBytes,
    createdAt = createdAt,
)

fun ScannedDocument.toEntity(): ScannedDocumentEntity = ScannedDocumentEntity(
    id = id,
    title = title,
    pdfPath = pdfPath,
    thumbnailPath = thumbnailPath,
    pageCount = pageCount,
    fileSizeBytes = fileSizeBytes,
    createdAt = createdAt,
)
