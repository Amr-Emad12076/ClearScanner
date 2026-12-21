package com.clearscanner.app

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.ui.camera.CameraScreen
import com.clearscanner.app.ui.home.ExportPdfResult
import com.clearscanner.app.ui.home.HomeScreen
import com.clearscanner.app.ui.home.HomeViewModel
import com.clearscanner.app.ui.home.MediaStorePdfExporter
import com.clearscanner.app.ui.review.AdjustCornersScreen
import com.clearscanner.app.ui.review.ReviewScreen
import com.clearscanner.app.ui.scan.ScanSessionEvent
import com.clearscanner.app.ui.scan.ScanSessionViewModel
import com.clearscanner.app.ui.theme.ClearScannerTheme
import com.clearscanner.app.ui.viewer.PdfViewerScreen
import kotlinx.coroutines.launch

private enum class AppRoute {
    HOME,
    CAMERA,
    REVIEW,
    ADJUST_CORNERS,
    PDF_VIEWER,
}

class MainActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val wrappedContext = if (appLocales.isEmpty) {
            val currentLang = ConfigurationCompat.getLocales(newBase.resources.configuration)[0]?.language
            if (currentLang != DEFAULT_LOCALE_TAG) {
                val arLocale = Locale(DEFAULT_LOCALE_TAG)
                val config = Configuration(newBase.resources.configuration).apply {
                    setLocale(arLocale)
                    setLayoutDirection(arLocale)
                }
                newBase.createConfigurationContext(config)
            } else {
                newBase
            }
        } else {
            newBase
        }
        super.attachBaseContext(wrappedContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Guarded Arabic RTL default applied AFTER super.onCreate so Android 13+ LocaleManager is ready.
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(DEFAULT_LOCALE_TAG))
        }

        val appContainer = (application as ClearScannerApplication).container

        setContent {
            val config = LocalConfiguration.current
            val activeLang = ConfigurationCompat.getLocales(config)[0]?.language ?: DEFAULT_LOCALE_TAG
            val layoutDirection = if (activeLang == DEFAULT_LOCALE_TAG || activeLang == "he" || activeLang == "fa" || activeLang == "ur") {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                ClearScannerTheme {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = appContainer.homeViewModelFactory,
                )
                val sessionViewModel: ScanSessionViewModel = viewModel(
                    factory = appContainer.scanSessionViewModelFactory,
                )
                val sessionState by sessionViewModel.uiState.collectAsStateWithLifecycle()
                val coroutineScope = rememberCoroutineScope()

                var currentRoute by remember { mutableStateOf(AppRoute.HOME) }
                var returnToReviewFromCamera by remember { mutableStateOf(false) }
                var viewerDocument by remember { mutableStateOf<ScannedDocument?>(null) }
                var pendingLegacyExport by remember { mutableStateOf<Pair<ScannedDocument, String>?>(null) }

                var homeSnackbarMsg by remember { mutableStateOf<String?>(null) }
                var viewerSnackbarMsg by remember { mutableStateOf<String?>(null) }

                val titlePrefix = stringResource(R.string.default_document_title_prefix)
                val importFailedMsg = stringResource(R.string.import_failed)
                val engineUnavailableMsg = stringResource(R.string.scanner_engine_unavailable)
                val fileMissingMsg = stringResource(R.string.snackbar_file_missing)
                val exportFailedMsg = stringResource(R.string.snackbar_export_failed)

                val showFeedback: (String) -> Unit = { message ->
                    if (currentRoute == AppRoute.PDF_VIEWER) {
                        viewerSnackbarMsg = message
                    } else {
                        homeSnackbarMsg = message
                    }
                }

                val legacyCreateDocLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/pdf"),
                ) { destUri ->
                    val pending = pendingLegacyExport
                    pendingLegacyExport = null
                    if (destUri != null && pending != null) {
                        val (doc, fileName) = pending
                        coroutineScope.launch {
                            val ok = MediaStorePdfExporter.copyPdfToUri(
                                context = this@MainActivity,
                                document = doc,
                                destinationUri = destUri,
                            )
                            showFeedback(
                                if (ok) {
                                    getString(R.string.snackbar_exported_downloads, fileName)
                                } else {
                                    exportFailedMsg
                                },
                            )
                        }
                    }
                }

                val exportDownloads: (ScannedDocument) -> Unit = { document ->
                    coroutineScope.launch {
                        when (val result = MediaStorePdfExporter.exportToDownloads(this@MainActivity, document)) {
                            is ExportPdfResult.Exported -> {
                                showFeedback(getString(R.string.snackbar_exported_downloads, result.fileName))
                            }
                            is ExportPdfResult.RequiresLegacyPicker -> {
                                pendingLegacyExport = document to result.suggestedFileName
                                legacyCreateDocLauncher.launch(result.suggestedFileName)
                            }
                            ExportPdfResult.FileMissing -> showFeedback(fileMissingMsg)
                            ExportPdfResult.Failed -> showFeedback(exportFailedMsg)
                        }
                    }
                }

                val galleryPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        sessionViewModel.importGalleryImages(uris, titlePrefix)
                    }
                }

                val openGalleryImport: () -> Unit = {
                    galleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                }

                LaunchedEffect(sessionViewModel) {
                    sessionViewModel.events.collect { event ->
                        when (event) {
                            ScanSessionEvent.OpenReview -> currentRoute = AppRoute.REVIEW
                            ScanSessionEvent.Saved -> currentRoute = AppRoute.HOME
                            ScanSessionEvent.ImportFailed -> {
                                if (currentRoute == AppRoute.HOME) {
                                    homeSnackbarMsg = importFailedMsg
                                }
                            }
                            ScanSessionEvent.EngineUnavailable -> {
                                if (currentRoute == AppRoute.HOME) {
                                    homeSnackbarMsg = engineUnavailableMsg
                                }
                            }
                            else -> Unit
                        }
                    }
                }

                BackHandler(enabled = currentRoute != AppRoute.HOME) {
                    when (currentRoute) {
                        AppRoute.ADJUST_CORNERS -> currentRoute = AppRoute.REVIEW
                        AppRoute.PDF_VIEWER -> {
                            viewerDocument = null
                            currentRoute = AppRoute.HOME
                        }
                        AppRoute.REVIEW -> {
                            sessionViewModel.discardSession()
                            currentRoute = AppRoute.HOME
                        }
                        AppRoute.CAMERA -> {
                            if (returnToReviewFromCamera && sessionState.pages.isNotEmpty()) {
                                returnToReviewFromCamera = false
                                currentRoute = AppRoute.REVIEW
                            } else {
                                sessionViewModel.discardSession()
                                currentRoute = AppRoute.HOME
                            }
                        }
                        AppRoute.HOME -> Unit
                    }
                }

                when (currentRoute) {
                    AppRoute.HOME -> {
                        HomeScreen(
                            viewModel = homeViewModel,
                            onOpenCamera = {
                                returnToReviewFromCamera = false
                                currentRoute = AppRoute.CAMERA
                            },
                            onImportGallery = openGalleryImport,
                            onOpenDocument = { doc ->
                                viewerDocument = doc
                                currentRoute = AppRoute.PDF_VIEWER
                            },
                            onExportDownloads = exportDownloads,
                            isBusyImporting = sessionState.isProcessing,
                            externalSnackbarMessage = homeSnackbarMsg,
                            onExternalSnackbarShown = { homeSnackbarMsg = null },
                        )
                    }

                    AppRoute.CAMERA -> {
                        CameraScreen(
                            sessionViewModel = sessionViewModel,
                            openCvProcessor = appContainer.openCvProcessor,
                            onClose = {
                                if (returnToReviewFromCamera && sessionState.pages.isNotEmpty()) {
                                    returnToReviewFromCamera = false
                                    currentRoute = AppRoute.REVIEW
                                } else {
                                    sessionViewModel.discardSession()
                                    currentRoute = AppRoute.HOME
                                }
                            },
                            onOpenReview = {
                                if (sessionState.pages.isNotEmpty()) {
                                    returnToReviewFromCamera = false
                                    currentRoute = AppRoute.REVIEW
                                }
                            },
                            onImportGallery = openGalleryImport,
                        )
                    }

                    AppRoute.REVIEW -> {
                        ReviewScreen(
                            sessionViewModel = sessionViewModel,
                            onAddPage = {
                                returnToReviewFromCamera = true
                                currentRoute = AppRoute.CAMERA
                            },
                            onAdjustCorners = {
                                if (sessionState.activePage != null) {
                                    currentRoute = AppRoute.ADJUST_CORNERS
                                }
                            },
                            onDiscard = {
                                sessionViewModel.discardSession()
                                currentRoute = AppRoute.HOME
                            },
                        )
                    }

                    AppRoute.ADJUST_CORNERS -> {
                        val activePage = sessionState.activePage
                        if (activePage != null) {
                            AdjustCornersScreen(
                                page = activePage,
                                onConfirm = { newQuad ->
                                    sessionViewModel.updateActivePageCorners(newQuad)
                                    currentRoute = AppRoute.REVIEW
                                },
                                onCancel = { currentRoute = AppRoute.REVIEW },
                            )
                        } else {
                            currentRoute = AppRoute.REVIEW
                        }
                    }

                    AppRoute.PDF_VIEWER -> {
                        val activeDoc = viewerDocument
                        if (activeDoc != null) {
                            PdfViewerScreen(
                                document = activeDoc,
                                onBack = {
                                    viewerDocument = null
                                    currentRoute = AppRoute.HOME
                                },
                                onExportDownloads = exportDownloads,
                                externalSnackbarMessage = viewerSnackbarMsg,
                                onExternalSnackbarShown = { viewerSnackbarMsg = null },
                            )
                        } else {
                            currentRoute = AppRoute.HOME
                        }
                    }
                }
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_LOCALE_TAG = "ar"
    }
}
