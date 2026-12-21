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

    private val searchQuery = MutableStateFlow("")
    private val pendingDeleteDocument = MutableStateFlow<ScannedDocument?>(null)

    private val _events = MutableSharedFlow<HomeUiEvent>()
    val events: SharedFlow<HomeUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeDocuments(),
        searchQuery,
        pendingDeleteDocument,
    ) { allDocuments, query, pendingDelete ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            allDocuments
        } else {
            allDocuments.filter { it.title.contains(trimmed, ignoreCase = true) }
        }
        HomeUiState(
            documents = filtered,
            searchQuery = query,
            totalDocumentCount = allDocuments.size,
            isLoading = false,
            pendingDeleteDocument = pendingDelete,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(),
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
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
