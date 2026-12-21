package com.clearscanner.app.ui.home

import com.clearscanner.app.domain.model.ScannedDocument

data class HomeUiState(
    val documents: List<ScannedDocument> = emptyList(),
    val isLoading: Boolean = true,
    val isSavingScan: Boolean = false,
    val pendingDeleteDocument: ScannedDocument? = null,
)

sealed interface HomeUiEvent {
    data object SaveFailed : HomeUiEvent
    data object DeleteFailed : HomeUiEvent
    data object DocumentDeleted : HomeUiEvent
    data object ScannerUnavailable : HomeUiEvent
}
