package com.clearscanner.app.data.repository

import com.clearscanner.app.data.local.ScannedDocumentDao
import com.clearscanner.app.data.local.toDomain
import com.clearscanner.app.data.local.toEntity
import com.clearscanner.app.data.storage.ScanFileStorage
import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.domain.repository.DocumentRepository
import com.clearscanner.app.domain.util.DocumentFormatters
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.TimeZone
import java.util.UUID

class DocumentRepositoryImpl(
    private val dao: ScannedDocumentDao,
    private val storage: ScanFileStorage,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val timeZoneProvider: () -> TimeZone = TimeZone::getDefault,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DocumentRepository {

    override fun observeDocuments(): Flow<List<ScannedDocument>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun saveProcessedDocument(
        renderedPagePaths: List<String>,
        customTitle: String?,
        titlePrefix: String,
    ): ScannedDocument = withContext(ioDispatcher) {
        require(renderedPagePaths.isNotEmpty()) { "At least one page is required" }

        val id = idGenerator()
        val createdAt = clock()
        val timeZone = timeZoneProvider()
        val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: DocumentFormatters.generateDocumentTitle(titlePrefix, createdAt, timeZone)
        val pdfFileName = DocumentFormatters.generateSafePdfFileName(createdAt, timeZone)

        try {
            val persisted = storage.persistGeneratedPdf(
                documentId = id,
                pdfFileName = pdfFileName,
                pageImagePaths = renderedPagePaths,
            )

            val document = ScannedDocument(
                id = id,
                title = title,
                pdfPath = persisted.pdfPath,
                thumbnailPath = persisted.thumbnailPath,
                pageCount = renderedPagePaths.size,
                fileSizeBytes = persisted.fileSizeBytes,
                createdAt = createdAt,
            )
            dao.insert(document.toEntity())
            document
        } catch (error: Throwable) {
            runCatching { storage.deleteScanDirectory(id) }
            throw error
        }
    }

    override suspend fun deleteDocument(id: String) = withContext(ioDispatcher) {
        dao.deleteById(id)
        storage.deleteScanDirectory(id)
    }
}
