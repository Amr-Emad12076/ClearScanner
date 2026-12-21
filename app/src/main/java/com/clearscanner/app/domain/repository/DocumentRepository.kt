package com.clearscanner.app.domain.repository

import com.clearscanner.app.domain.model.ScannedDocument
import kotlinx.coroutines.flow.Flow

interface DocumentRepository {
    fun observeDocuments(): Flow<List<ScannedDocument>>

    suspend fun saveScannedDocument(
        pdfSourceUri: String,
        thumbnailSourceUri: String?,
        pageCount: Int,
        titlePrefix: String,
    ): ScannedDocument

    suspend fun deleteDocument(id: String)
}
