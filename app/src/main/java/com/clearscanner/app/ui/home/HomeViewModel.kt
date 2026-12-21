package com.clearscanner.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.domain.repository.DocumentRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: DocumentRepository,
) : ViewModel() {

    private val isSavingScan = MutableStateFlow(false)
    private val pendingDeleteDocument = MutableStateFlow<ScannedDocument?>(null)

    private val _events = MutableSharedFlow<HomeUiEvent>()
    val events: SharedFlow<HomeUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeDocuments(),
        isSavingScan,
        pendingDeleteDocument,
    ) { documents, saving, pendingDelete ->
        HomeUiState(
            documents = documents,
            isLoading = false,
            isSavingScan = saving,
            pendingDeleteDocument = pendingDelete,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(),
    )

    fun onScanCompleted(
        pdfUri: String,
        firstPageThumbnailUri: String?,
        pageCount: Int,
        titlePrefix: String,
    ) {
        if (isSavingScan.value) return
        viewModelScope.launch {
            isSavingScan.value = true
            try {
                repository.saveScannedDocument(
                    pdfSourceUri = pdfUri,
                    thumbnailSourceUri = firstPageThumbnailUri,
                    pageCount = pageCount,
                    titlePrefix = titlePrefix,
                )
            } catch (_: Throwable) {
                _events.emit(HomeUiEvent.SaveFailed)
            } finally {
                isSavingScan.value = false
            }
        }
    }

    fun onScanSaveFailed() {
        viewModelScope.launch {
            _events.emit(HomeUiEvent.SaveFailed)
        }
    }

    fun onScannerLaunchFailed() {
        viewModelScope.launch {
            _events.emit(HomeUiEvent.ScannerUnavailable)
        }
    }

    fun onRequestDelete(document: ScannedDocument) {
        pendingDeleteDocument.value = document
    }

    fun onDismissDelete() {
        pendingDeleteDocument.value = null
    }

    fun onConfirmDelete() {
        val document = pendingDeleteDocument.value ?: return
        pendingDeleteDocument.value = null
        viewModelScope.launch {
            try {
                repository.deleteDocument(document.id)
                _events.emit(HomeUiEvent.DocumentDeleted)
            } catch (_: Throwable) {
                _events.emit(HomeUiEvent.DeleteFailed)
            }
        }
    }
}
