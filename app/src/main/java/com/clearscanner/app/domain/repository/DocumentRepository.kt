package com.clearscanner.app.domain.repository

import com.clearscanner.app.domain.model.ScannedDocument
import kotlinx.coroutines.flow.Flow

interface DocumentRepository {
    fun observeDocuments(): Flow<List<ScannedDocument>>

    suspend fun saveProcessedDocument(
        renderedPagePaths: List<String>,
        customTitle: String?,
        titlePrefix: String,
    ): ScannedDocument

    suspend fun deleteDocument(id: String)
}
