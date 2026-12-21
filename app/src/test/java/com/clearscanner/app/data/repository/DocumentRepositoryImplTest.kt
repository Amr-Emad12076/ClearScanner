package com.clearscanner.app.data.repository

import com.clearscanner.app.data.local.ScannedDocumentDao
import com.clearscanner.app.data.local.ScannedDocumentEntity
import com.clearscanner.app.data.storage.PersistedScanFiles
import com.clearscanner.app.data.storage.ScanFileStorage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentRepositoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val utc = TimeZone.getTimeZone("UTC")

    private fun fixedMillis(year: Int, monthOneBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            clear()
            set(year, monthOneBased - 1, day, hour, minute, 0)
        }.timeInMillis
    }

    @Test
    fun saveScannedDocument_persistsFilesAndEmitsNewestFirst() = runTest {
        val dao = FakeScannedDocumentDao()
        val storage = TempFolderScanFileStorage(tempFolder.root)
        val sourcePdf = tempFolder.newFile("src.pdf").apply { writeBytes(ByteArray(2048) { 1 }) }
        val sourceThumb = tempFolder.newFile("src.jpg").apply { writeBytes(ByteArray(512) { 2 }) }

        var nextId = 1
        var nextTime = fixedMillis(2026, 12, 20, 10, 0)
        val repository = DocumentRepositoryImpl(
            dao = dao,
            storage = storage,
            clock = { nextTime },
            idGenerator = { "doc-${nextId++}" },
            timeZoneProvider = { utc },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val first = repository.saveScannedDocument(
            pdfSourceUri = sourcePdf.absolutePath,
            thumbnailSourceUri = sourceThumb.absolutePath,
            pageCount = 3,
            titlePrefix = "مستند",
        )

        nextTime = fixedMillis(2026, 12, 20, 12, 30)
        val second = repository.saveScannedDocument(
            pdfSourceUri = sourcePdf.absolutePath,
            thumbnailSourceUri = sourceThumb.absolutePath,
            pageCount = 1,
            titlePrefix = "مستند",
        )

        assertEquals("مستند 2026-12-20 10-00", first.title)
        assertEquals(2048L, first.fileSizeBytes)
        assertEquals(3, first.pageCount)
        assertTrue(File(first.pdfPath).exists())
        assertNotNull(first.thumbnailPath)
        assertTrue(File(first.thumbnailPath!!).exists())

        val observed = repository.observeDocuments().first()
        assertEquals(listOf(second.id, first.id), observed.map { it.id })
    }

    @Test
    fun saveScannedDocument_succeedsWithoutThumbnail() = runTest {
        val dao = FakeScannedDocumentDao()
        val storage = TempFolderScanFileStorage(tempFolder.root)
        val sourcePdf = tempFolder.newFile("only.pdf").apply { writeBytes(ByteArray(1024) { 3 }) }

        val repository = DocumentRepositoryImpl(
            dao = dao,
            storage = storage,
            clock = { fixedMillis(2026, 12, 20, 14, 15) },
            idGenerator = { "no-thumb-id" },
            timeZoneProvider = { utc },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val saved = repository.saveScannedDocument(
            pdfSourceUri = sourcePdf.absolutePath,
            thumbnailSourceUri = null,
            pageCount = 0,
            titlePrefix = "Document",
        )

        assertNull(saved.thumbnailPath)
        assertEquals(1, saved.pageCount)
        assertEquals(1024L, saved.fileSizeBytes)
        assertTrue(File(saved.pdfPath).exists())
    }

    @Test
    fun saveScannedDocument_cleansUpDirectoryWhenDaoInsertFails() = runTest {
        val dao = FakeScannedDocumentDao(failOnInsert = true)
        val storage = TempFolderScanFileStorage(tempFolder.root)
        val sourcePdf = tempFolder.newFile("fail.pdf").apply { writeBytes(ByteArray(512) { 4 }) }

        val repository = DocumentRepositoryImpl(
            dao = dao,
            storage = storage,
            clock = { fixedMillis(2026, 12, 20, 15, 0) },
            idGenerator = { "rollback-id" },
            timeZoneProvider = { utc },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        var threw = false
        try {
            repository.saveScannedDocument(
                pdfSourceUri = sourcePdf.absolutePath,
                thumbnailSourceUri = null,
                pageCount = 2,
                titlePrefix = "مستند",
            )
        } catch (_: IllegalStateException) {
            threw = true
        }

        assertTrue(threw)
        assertFalse(File(tempFolder.root, "scans/rollback-id").exists())
        assertTrue(dao.observeAll().first().isEmpty())
    }

    @Test
    fun deleteDocument_removesDatabaseEntryAndFilesOnDisk() = runTest {
        val dao = FakeScannedDocumentDao()
        val storage = TempFolderScanFileStorage(tempFolder.root)
        val sourcePdf = tempFolder.newFile("delete.pdf").apply { writeBytes(ByteArray(256) { 5 }) }

        val repository = DocumentRepositoryImpl(
            dao = dao,
            storage = storage,
            clock = { fixedMillis(2026, 12, 20, 16, 45) },
            idGenerator = { "delete-id" },
            timeZoneProvider = { utc },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val saved = repository.saveScannedDocument(
            pdfSourceUri = sourcePdf.absolutePath,
            thumbnailSourceUri = null,
            pageCount = 1,
            titlePrefix = "مستند",
        )
        val scanDir = File(tempFolder.root, "scans/delete-id")
        assertTrue(scanDir.exists())

        repository.deleteDocument(saved.id)

        assertFalse(scanDir.exists())
        assertTrue(repository.observeDocuments().first().isEmpty())
    }

    private class FakeScannedDocumentDao(
        private val failOnInsert: Boolean = false,
    ) : ScannedDocumentDao {
        private val items = MutableStateFlow<List<ScannedDocumentEntity>>(emptyList())

        override fun observeAll(): Flow<List<ScannedDocumentEntity>> =
            items.map { list -> list.sortedByDescending { it.createdAt } }

        override suspend fun getById(id: String): ScannedDocumentEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun insert(entity: ScannedDocumentEntity) {
            if (failOnInsert) {
                throw IllegalStateException("Simulated database write failure")
            }
            items.value = items.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun deleteById(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    private class TempFolderScanFileStorage(
        private val rootDir: File,
    ) : ScanFileStorage {
        override suspend fun persistScan(
            documentId: String,
            pdfSourceUri: String,
            thumbnailSourceUri: String?,
            pdfFileName: String,
        ): PersistedScanFiles {
            val dir = File(rootDir, "scans/$documentId").apply { mkdirs() }
            val pdfTarget = File(dir, pdfFileName)
            File(pdfSourceUri).copyTo(pdfTarget, overwrite = true)

            val thumbPath = thumbnailSourceUri?.let { src ->
                val thumbTarget = File(dir, "thumbnail.jpg")
                File(src).copyTo(thumbTarget, overwrite = true)
                thumbTarget.absolutePath
            }

            return PersistedScanFiles(
                pdfPath = pdfTarget.absolutePath,
                thumbnailPath = thumbPath,
                fileSizeBytes = pdfTarget.length(),
            )
        }

        override suspend fun deleteScanDirectory(documentId: String) {
            File(rootDir, "scans/$documentId").deleteRecursively()
        }
    }
}
