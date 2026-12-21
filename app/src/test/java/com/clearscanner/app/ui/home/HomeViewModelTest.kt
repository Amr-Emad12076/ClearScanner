package com.clearscanner.app.ui.home

import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.domain.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_transitionsFromLoadingToDocumentsList() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository()
        val viewModel = HomeViewModel(fakeRepo)

        assertTrue(viewModel.uiState.value.isLoading)

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.documents.isEmpty())

        viewModel.onScanCompleted(
            pdfUri = "content://mlkit/doc.pdf",
            firstPageThumbnailUri = "content://mlkit/page1.jpg",
            pageCount = 2,
            titlePrefix = "مستند",
        )
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.documents.size)
        assertFalse(viewModel.uiState.value.isSavingScan)
        collectJob.cancel()
    }

    @Test
    fun onScanCompleted_emitsSaveFailedWhenRepositoryThrows() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository(failSave = true)
        val viewModel = HomeViewModel(fakeRepo)

        val events = mutableListOf<HomeUiEvent>()
        val eventJob = launch { viewModel.events.collect { events.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onScanCompleted(
            pdfUri = "content://mlkit/doc.pdf",
            firstPageThumbnailUri = null,
            pageCount = 1,
            titlePrefix = "مستند",
        )
        advanceUntilIdle()

        assertEquals(listOf(HomeUiEvent.SaveFailed), events)
        assertFalse(viewModel.uiState.value.isSavingScan)
        eventJob.cancel()
        stateJob.cancel()
    }

    @Test
    fun onScannerLaunchFailed_emitsScannerUnavailable() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository()
        val viewModel = HomeViewModel(fakeRepo)

        val eventDeferred = launch {
            assertEquals(HomeUiEvent.ScannerUnavailable, viewModel.events.first())
        }
        advanceUntilIdle()
        viewModel.onScannerLaunchFailed()
        advanceUntilIdle()
        eventDeferred.join()
    }

    @Test
    fun deleteFlow_requestDismissAndConfirmDeletesDocument() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository()
        val viewModel = HomeViewModel(fakeRepo)

        val events = mutableListOf<HomeUiEvent>()
        val eventJob = launch { viewModel.events.collect { events.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onScanCompleted("content://doc.pdf", null, 1, "مستند")
        advanceUntilIdle()
        val document = viewModel.uiState.value.documents.single()

        viewModel.onRequestDelete(document)
        advanceUntilIdle()
        assertEquals(document, viewModel.uiState.value.pendingDeleteDocument)

        viewModel.onDismissDelete()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.pendingDeleteDocument)
        assertEquals(1, viewModel.uiState.value.documents.size)

        viewModel.onRequestDelete(document)
        advanceUntilIdle()
        viewModel.onConfirmDelete()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingDeleteDocument)
        assertTrue(viewModel.uiState.value.documents.isEmpty())
        assertEquals(listOf(HomeUiEvent.DocumentDeleted), events)

        eventJob.cancel()
        stateJob.cancel()
    }

    @Test
    fun onConfirmDelete_emitsDeleteFailedWhenRepositoryThrows() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository(failDelete = true)
        val viewModel = HomeViewModel(fakeRepo)

        val events = mutableListOf<HomeUiEvent>()
        val eventJob = launch { viewModel.events.collect { events.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onScanCompleted("content://doc.pdf", null, 1, "مستند")
        advanceUntilIdle()
        val document = viewModel.uiState.value.documents.single()

        viewModel.onRequestDelete(document)
        advanceUntilIdle()
        viewModel.onConfirmDelete()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingDeleteDocument)
        assertEquals(1, viewModel.uiState.value.documents.size)
        assertEquals(listOf(HomeUiEvent.DeleteFailed), events)

        eventJob.cancel()
        stateJob.cancel()
    }

    private class FakeDocumentRepository(
        private val failSave: Boolean = false,
        private val failDelete: Boolean = false,
    ) : DocumentRepository {
        private val docs = MutableStateFlow<List<ScannedDocument>>(emptyList())
        private var nextId = 1

        override fun observeDocuments(): Flow<List<ScannedDocument>> = docs

        override suspend fun saveScannedDocument(
            pdfSourceUri: String,
            thumbnailSourceUri: String?,
            pageCount: Int,
            titlePrefix: String,
        ): ScannedDocument {
            if (failSave) {
                throw IllegalStateException("Save failure")
            }
            val doc = ScannedDocument(
                id = "id-${nextId++}",
                title = "$titlePrefix 2026-12-20 20-45",
                pdfPath = "/tmp/doc.pdf",
                thumbnailPath = thumbnailSourceUri,
                pageCount = pageCount,
                fileSizeBytes = 1024L,
                createdAt = 1_700_000_000_000L,
            )
            docs.value = listOf(doc) + docs.value
            return doc
        }

        override suspend fun deleteDocument(id: String) {
            if (failDelete) {
                throw IllegalStateException("Delete failure")
            }
            docs.value = docs.value.filterNot { it.id == id }
        }
    }
}
