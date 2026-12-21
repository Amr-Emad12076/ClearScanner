package com.clearscanner.app.ui.scan

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.scanner.BitmapLoader
import com.clearscanner.app.data.scanner.ScanSessionStore
import com.clearscanner.app.domain.repository.DocumentRepository
import com.clearscanner.app.domain.scanner.DocumentImageProcessor
import com.clearscanner.app.domain.scanner.DocumentQuad
import com.clearscanner.app.domain.scanner.ScanFilter
import com.clearscanner.app.domain.util.DocumentFormatters
import com.clearscanner.app.domain.util.moveItemInList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ScanSessionPage(
    val pageId: String,
    val originalPath: String,
    val warpedPath: String,
    val renderedPath: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val quad: DocumentQuad,
    val autoDetectedQuad: DocumentQuad,
    val rotationDegrees: Int = 0,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val highContrast: Boolean = false,
    val warpedVersion: Long = 1L,
    val renderVersion: Long = 1L,
)

data class ScanSessionUiState(
    val pages: List<ScanSessionPage> = emptyList(),
    val activePageIndex: Int = 0,
    val documentTitle: String = "",
    val isProcessing: Boolean = false,
    val isSaving: Boolean = false,
    val lastCapturedPreviewPath: String? = null,
    val lastCapturedPreviewVersion: Long = 0L,
) {
    val activePage: ScanSessionPage?
        get() = pages.getOrNull(activePageIndex)
}

sealed interface ScanSessionEvent {
    data object Saved : ScanSessionEvent
    data object OpenReview : ScanSessionEvent
    data object EngineUnavailable : ScanSessionEvent
    data object ImportFailed : ScanSessionEvent
    data object CaptureFailed : ScanSessionEvent
    data object SaveFailed : ScanSessionEvent
}

class ScanSessionViewModel(
    private val appContext: Context,
    private val repository: DocumentRepository,
    private val imageProcessor: DocumentImageProcessor,
    private val sessionStore: ScanSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScanSessionUiState())
    val uiState: StateFlow<ScanSessionUiState> = _uiState

    private val _events = MutableSharedFlow<ScanSessionEvent>()
    val events: SharedFlow<ScanSessionEvent> = _events.asSharedFlow()

    private var currentSessionDir: File? = null

    fun ensureSessionStarted(titlePrefix: String) {
        if (currentSessionDir == null) {
            currentSessionDir = sessionStore.newSessionDir()
        }
        if (_uiState.value.documentTitle.isBlank()) {
            val defaultTitle = DocumentFormatters.generateDocumentTitle(
                prefix = titlePrefix,
                createdAtMillis = System.currentTimeMillis(),
            )
            _uiState.update { it.copy(documentTitle = defaultTitle) }
        }
    }

    fun newTempCaptureFile(titlePrefix: String): File {
        ensureSessionStarted(titlePrefix)
        return sessionStore.newTempCaptureFile(requireNotNull(currentSessionDir))
    }

    fun addCapturedPhoto(
        tempPhotoFile: File,
        hintedQuad: DocumentQuad?,
        titlePrefix: String,
    ) {
        if (_uiState.value.isProcessing || _uiState.value.isSaving) return
        ensureSessionStarted(titlePrefix)

        viewModelScope.launch {
            if (!imageProcessor.isAvailable()) {
                tempPhotoFile.delete()
                _events.emit(ScanSessionEvent.EngineUnavailable)
                return@launch
            }

            _uiState.update { it.copy(isProcessing = true) }
            try {
                val sessionDir = requireNotNull(currentSessionDir)
                val pageId = UUID.randomUUID().toString()
                val origFile = File(sessionDir, "${pageId}_orig.jpg")
                val warpedFile = File(sessionDir, "${pageId}_warped_1.jpg")
                val renderFile = File(sessionDir, "${pageId}_render_1.jpg")

                val (origW, origH) = withContext(Dispatchers.IO) {
                    val dims = BitmapLoader.normalizeFileToUprightJpeg(
                        sourceFile = tempPhotoFile,
                        destFile = origFile,
                        maxLongEdge = 2400,
                    )
                    tempPhotoFile.delete()
                    dims
                }

                val detected = imageProcessor.detectQuadFromFile(
                    imagePath = origFile.absolutePath,
                    strictGalleryMode = false,
                )
                    ?: hintedQuad?.takeIf { DocumentQuad.isValid(it) }
                    ?: DocumentQuad.FULL_FRAME

                imageProcessor.warpAndRotateToFile(
                    originalPath = origFile.absolutePath,
                    quad = detected,
                    rotationDegrees = 0,
                    outputPath = warpedFile.absolutePath,
                )
                imageProcessor.applyFilterToFile(
                    warpedPath = warpedFile.absolutePath,
                    filter = ScanFilter.MAGIC_COLOR,
                    highContrast = false,
                    outputPath = renderFile.absolutePath,
                )

                val page = ScanSessionPage(
                    pageId = pageId,
                    originalPath = origFile.absolutePath,
                    warpedPath = warpedFile.absolutePath,
                    renderedPath = renderFile.absolutePath,
                    originalWidth = origW,
                    originalHeight = origH,
                    quad = detected,
                    autoDetectedQuad = detected,
                    rotationDegrees = 0,
                    filter = ScanFilter.MAGIC_COLOR,
                    highContrast = false,
                    warpedVersion = 1L,
                    renderVersion = 1L,
                )

                _uiState.update { state ->
                    val updated = state.pages + page
                    state.copy(
                        pages = updated,
                        activePageIndex = updated.lastIndex,
                        isProcessing = false,
                        lastCapturedPreviewPath = page.renderedPath,
                        lastCapturedPreviewVersion = page.renderVersion,
                    )
                }

                delay(CAPTURE_PREVIEW_DURATION_MS)
                _uiState.update { state ->
                    if (state.lastCapturedPreviewPath == page.renderedPath) {
                        state.copy(lastCapturedPreviewPath = null)
                    } else {
                        state
                    }
                }
            } catch (_: Throwable) {
                tempPhotoFile.delete()
                _uiState.update { it.copy(isProcessing = false, lastCapturedPreviewPath = null) }
                _events.emit(ScanSessionEvent.CaptureFailed)
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>, titlePrefix: String) {
        if (uris.isEmpty() || _uiState.value.isProcessing || _uiState.value.isSaving) return
        ensureSessionStarted(titlePrefix)

        viewModelScope.launch {
            if (!imageProcessor.isAvailable()) {
                _events.emit(ScanSessionEvent.EngineUnavailable)
                return@launch
            }

            _uiState.update { it.copy(isProcessing = true) }
            val importedPages = mutableListOf<ScanSessionPage>()
            try {
                val sessionDir = requireNotNull(currentSessionDir)
                for (uri in uris) {
                    val pageId = UUID.randomUUID().toString()
                    val origFile = File(sessionDir, "${pageId}_orig.jpg")
                    val warpedFile = File(sessionDir, "${pageId}_warped_1.jpg")
                    val renderFile = File(sessionDir, "${pageId}_render_1.jpg")

                    val (origW, origH) = withContext(Dispatchers.IO) {
                        BitmapLoader.copyUriToUprightJpeg(
                            context = appContext,
                            sourceUri = uri,
                            destFile = origFile,
                            maxLongEdge = 2400,
                        )
                    }

                    // Strict gallery mode: defaults safely to FULL_FRAME if no clear outer desk boundary exists.
                    val detected = imageProcessor.detectQuadFromFile(
                        imagePath = origFile.absolutePath,
                        strictGalleryMode = true,
                    ) ?: DocumentQuad.FULL_FRAME

                    imageProcessor.warpAndRotateToFile(
                        originalPath = origFile.absolutePath,
                        quad = detected,
                        rotationDegrees = 0,
                        outputPath = warpedFile.absolutePath,
                    )
                    imageProcessor.applyFilterToFile(
                        warpedPath = warpedFile.absolutePath,
                        filter = ScanFilter.MAGIC_COLOR,
                        highContrast = false,
                        outputPath = renderFile.absolutePath,
                    )

                    importedPages.add(
                        ScanSessionPage(
                            pageId = pageId,
                            originalPath = origFile.absolutePath,
                            warpedPath = warpedFile.absolutePath,
                            renderedPath = renderFile.absolutePath,
                            originalWidth = origW,
                            originalHeight = origH,
                            quad = detected,
                            autoDetectedQuad = detected,
                            rotationDegrees = 0,
                            filter = ScanFilter.MAGIC_COLOR,
                            highContrast = false,
                            warpedVersion = 1L,
                            renderVersion = 1L,
                        ),
                    )
                }

                if (importedPages.isEmpty()) {
                    _uiState.update { it.copy(isProcessing = false) }
                    _events.emit(ScanSessionEvent.ImportFailed)
                    return@launch
                }

                _uiState.update { state ->
                    val merged = state.pages + importedPages
                    state.copy(
                        pages = merged,
                        activePageIndex = state.pages.size,
                        isProcessing = false,
                    )
                }
                _events.emit(ScanSessionEvent.OpenReview)
            } catch (_: Throwable) {
                _uiState.update { it.copy(isProcessing = false) }
                _events.emit(ScanSessionEvent.ImportFailed)
            }
        }
    }

    fun setActivePageIndex(index: Int) {
        _uiState.update { state ->
            if (index in state.pages.indices) {
                state.copy(activePageIndex = index)
            } else {
                state
            }
        }
    }

    fun moveActivePage(delta: Int) {
        _uiState.update { state ->
            val from = state.activePageIndex
            val to = (from + delta).coerceIn(0, (state.pages.size - 1).coerceAtLeast(0))
            if (from == to || state.pages.size <= 1) {
                state
            } else {
                state.copy(
                    pages = moveItemInList(state.pages, from, to),
                    activePageIndex = to,
                )
            }
        }
    }

    fun updateTitle(newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotEmpty()) {
            _uiState.update { it.copy(documentTitle = cleaned) }
        }
    }

    fun setFilterForActivePage(filter: ScanFilter) {
        val state = _uiState.value
        val page = state.activePage ?: return
        if (page.filter == filter || state.isProcessing || state.isSaving) return
        val nextHighContrast = if (filter == ScanFilter.ORIGINAL) false else page.highContrast
        reapplyFilterOnActivePage(filter = filter, highContrast = nextHighContrast)
    }

    fun toggleHighContrastForActivePage() {
        val state = _uiState.value
        val page = state.activePage ?: return
        if (state.isProcessing || state.isSaving) return
        // If user taps Enhance while on ORIGINAL, jump to MAGIC_COLOR + highContrast for immediate visible effect.
        if (page.filter == ScanFilter.ORIGINAL) {
            reapplyFilterOnActivePage(filter = ScanFilter.MAGIC_COLOR, highContrast = true)
        } else {
            reapplyFilterOnActivePage(filter = page.filter, highContrast = !page.highContrast)
        }
    }

    fun applyFilterToAllPages(filter: ScanFilter, highContrast: Boolean) {
        val state = _uiState.value
        if (state.pages.isEmpty() || state.isProcessing || state.isSaving) return
        val sessionDir = currentSessionDir ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                val updatedPages = state.pages.map { page ->
                    if (page.filter == filter && page.highContrast == highContrast) {
                        page
                    } else {
                        val nextVer = page.renderVersion + 1L
                        val nextFile = File(sessionDir, "${page.pageId}_render_$nextVer.jpg")
                        imageProcessor.applyFilterToFile(
                            warpedPath = page.warpedPath,
                            filter = filter,
                            highContrast = highContrast,
                            outputPath = nextFile.absolutePath,
                        )
                        File(page.renderedPath).delete()
                        page.copy(
                            filter = filter,
                            highContrast = highContrast,
                            renderedPath = nextFile.absolutePath,
                            renderVersion = nextVer,
                        )
                    }
                }
                _uiState.update { it.copy(pages = updatedPages, isProcessing = false) }
            } catch (_: Throwable) {
                _uiState.update { it.copy(isProcessing = false) }
                _events.emit(ScanSessionEvent.CaptureFailed)
            }
        }
    }

    fun rotateActivePage90() {
        val state = _uiState.value
        val page = state.activePage ?: return
        if (state.isProcessing || state.isSaving) return
        val nextRotation = (page.rotationDegrees + 90) % 360
        rewarpAndRenderPage(
            pageIndex = state.activePageIndex,
            newQuad = page.quad,
            newRotation = nextRotation,
            newFilter = page.filter,
            newHighContrast = page.highContrast,
        )
    }

    fun updateActivePageCorners(newQuad: DocumentQuad) {
        val state = _uiState.value
        val page = state.activePage ?: return
        if (state.isProcessing || state.isSaving) return
        rewarpAndRenderPage(
            pageIndex = state.activePageIndex,
            newQuad = newQuad.clamped(),
            newRotation = page.rotationDegrees,
            newFilter = page.filter,
            newHighContrast = page.highContrast,
        )
    }

    fun deleteActivePage(): Boolean {
        val state = _uiState.value
        val page = state.activePage ?: return false
        val remaining = state.pages.toMutableList().apply { removeAt(state.activePageIndex) }
        viewModelScope.launch(Dispatchers.IO) {
            File(page.originalPath).delete()
            File(page.warpedPath).delete()
            File(page.renderedPath).delete()
        }
        val nextIndex = state.activePageIndex.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
        _uiState.update {
            it.copy(
                pages = remaining,
                activePageIndex = nextIndex,
            )
        }
        return remaining.isEmpty()
    }

    fun saveDocument(titlePrefix: String) {
        val state = _uiState.value
        if (state.pages.isEmpty() || state.isSaving || state.isProcessing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                repository.saveProcessedDocument(
                    renderedPagePaths = state.pages.map { it.renderedPath },
                    customTitle = state.documentTitle.takeIf { it.isNotBlank() },
                    titlePrefix = titlePrefix,
                )
                clearSessionFiles()
                _uiState.value = ScanSessionUiState()
                _events.emit(ScanSessionEvent.Saved)
            } catch (_: Throwable) {
                _uiState.update { it.copy(isSaving = false) }
                _events.emit(ScanSessionEvent.SaveFailed)
            }
        }
    }

    fun discardSession() {
        clearSessionFiles()
        _uiState.value = ScanSessionUiState()
    }

    override fun onCleared() {
        super.onCleared()
        clearSessionFiles()
    }

    private fun reapplyFilterOnActivePage(filter: ScanFilter, highContrast: Boolean) {
        val state = _uiState.value
        val pageIndex = state.activePageIndex
        val page = state.activePage ?: return
        val sessionDir = currentSessionDir ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                val nextRenderVer = page.renderVersion + 1L
                val nextRenderFile = File(sessionDir, "${page.pageId}_render_$nextRenderVer.jpg")
                imageProcessor.applyFilterToFile(
                    warpedPath = page.warpedPath,
                    filter = filter,
                    highContrast = highContrast,
                    outputPath = nextRenderFile.absolutePath,
                )
                val oldFile = File(page.renderedPath)
                if (oldFile.exists() && oldFile.absolutePath != nextRenderFile.absolutePath) {
                    oldFile.delete()
                }
                val updated = page.copy(
                    filter = filter,
                    highContrast = highContrast,
                    renderedPath = nextRenderFile.absolutePath,
                    renderVersion = nextRenderVer,
                )
                _uiState.update { current ->
                    val list = current.pages.toMutableList()
                    if (pageIndex in list.indices) {
                        list[pageIndex] = updated
                    }
                    current.copy(pages = list, isProcessing = false)
                }
            } catch (_: Throwable) {
                _uiState.update { it.copy(isProcessing = false) }
                _events.emit(ScanSessionEvent.CaptureFailed)
            }
        }
    }

    private fun rewarpAndRenderPage(
        pageIndex: Int,
        newQuad: DocumentQuad,
        newRotation: Int,
        newFilter: ScanFilter,
        newHighContrast: Boolean,
    ) {
        val state = _uiState.value
        val page = state.pages.getOrNull(pageIndex) ?: return
        val sessionDir = currentSessionDir ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            try {
                val nextWarpedVer = page.warpedVersion + 1L
                val nextRenderVer = page.renderVersion + 1L
                val nextWarpedFile = File(sessionDir, "${page.pageId}_warped_$nextWarpedVer.jpg")
                val nextRenderFile = File(sessionDir, "${page.pageId}_render_$nextRenderVer.jpg")

                imageProcessor.warpAndRotateToFile(
                    originalPath = page.originalPath,
                    quad = newQuad,
                    rotationDegrees = newRotation,
                    outputPath = nextWarpedFile.absolutePath,
                )
                imageProcessor.applyFilterToFile(
                    warpedPath = nextWarpedFile.absolutePath,
                    filter = newFilter,
                    highContrast = newHighContrast,
                    outputPath = nextRenderFile.absolutePath,
                )

                val oldWarped = File(page.warpedPath)
                if (oldWarped.exists() && oldWarped.absolutePath != nextWarpedFile.absolutePath) {
                    oldWarped.delete()
                }
                val oldRender = File(page.renderedPath)
                if (oldRender.exists() && oldRender.absolutePath != nextRenderFile.absolutePath) {
                    oldRender.delete()
                }

                val updatedPage = page.copy(
                    quad = newQuad,
                    rotationDegrees = newRotation,
                    filter = newFilter,
                    highContrast = newHighContrast,
                    warpedPath = nextWarpedFile.absolutePath,
                    renderedPath = nextRenderFile.absolutePath,
                    warpedVersion = nextWarpedVer,
                    renderVersion = nextRenderVer,
                )
                _uiState.update { current ->
                    val list = current.pages.toMutableList()
                    if (pageIndex in list.indices) {
                        list[pageIndex] = updatedPage
                    }
                    current.copy(pages = list, isProcessing = false)
                }
            } catch (_: Throwable) {
                _uiState.update { it.copy(isProcessing = false) }
                _events.emit(ScanSessionEvent.CaptureFailed)
            }
        }
    }

    private fun clearSessionFiles() {
        val dir = currentSessionDir
        currentSessionDir = null
        sessionStore.clearSessionDir(dir)
    }

    private companion object {
        const val CAPTURE_PREVIEW_DURATION_MS = 500L
    }
}
