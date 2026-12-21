package com.clearscanner.app.ui.home

import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.domain.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
    fun uiState_transitionsFromLoadingToDocumentsListAndFiltersBySearchQuery() = runTest(testDispatcher) {
        val fakeRepo = FakeDocumentRepository(
            initialDocs = listOf(
                ScannedDocument("1", "فاتورة شركة النور", "/a.pdf", null, 2, 1024L, 200L),
                ScannedDocument("2", "عقد إيجار 2026", "/b.pdf", null, 1, 512L, 100L),
            ),
        )
        val viewModel = HomeViewModel(fakeRepo)

        assertTrue(viewModel.uiState.value.isLoading)

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(2, viewModel.uiState.value.totalDocumentCount)
        assertEquals(2, viewModel.uiState.value.documents.size)

        viewModel.onSearchQueryChanged("فاتورة")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.documents.size)
        assertEquals("1", viewModel.uiState.value.documents.single().id)
        assertEquals(2, viewModel.uiState.value.totalDocumentCount)

        viewModel.onSearchQueryChanged("غير موجود")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.documents.isEmpty())
        assertEquals(2, viewModel.uiState.value.totalDocumentCount)

        viewModel.onSearchQueryChanged("")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.documents.size)
        collectJob.cancel()
    }

    @Test
    fun deleteFlow_requestDismissAndConfirmDeletesDocument() = runTest(testDispatcher) {
        val doc = ScannedDocument("id-1", "مستند 2026-12-20 20-45", "/tmp/doc.pdf", null, 1, 1024L, 1000L)
        val fakeRepo = FakeDocumentRepository(initialDocs = listOf(doc))
        val viewModel = HomeViewModel(fakeRepo)

        val events = mutableListOf<HomeUiEvent>()
        val eventJob = launch { viewModel.events.collect { events.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onRequestDelete(doc)
        advanceUntilIdle()
        assertEquals(doc, viewModel.uiState.value.pendingDeleteDocument)

        viewModel.onDismissDelete()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.pendingDeleteDocument)
        assertEquals(1, viewModel.uiState.value.documents.size)

        viewModel.onRequestDelete(doc)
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
        val doc = ScannedDocument("id-1", "مستند 2026-12-20 20-45", "/tmp/doc.pdf", null, 1, 1024L, 1000L)
        val fakeRepo = FakeDocumentRepository(initialDocs = listOf(doc), failDelete = true)
        val viewModel = HomeViewModel(fakeRepo)

        val events = mutableListOf<HomeUiEvent>()
        val eventJob = launch { viewModel.events.collect { events.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onRequestDelete(doc)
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
        initialDocs: List<ScannedDocument> = emptyList(),
        private val failDelete: Boolean = false,
    ) : DocumentRepository {
        private val docs = MutableStateFlow(initialDocs)
        private var nextId = 100

        override fun observeDocuments(): Flow<List<ScannedDocument>> = docs

        override suspend fun saveProcessedDocument(
            renderedPagePaths: List<String>,
            customTitle: String?,
            titlePrefix: String,
        ): ScannedDocument {
            val doc = ScannedDocument(
                id = "id-${nextId++}",
                title = customTitle ?: "$titlePrefix 2026-12-20 20-45",
                pdfPath = "/tmp/doc.pdf",
                thumbnailPath = null,
                pageCount = renderedPagePaths.size,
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
