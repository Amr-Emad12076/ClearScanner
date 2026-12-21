package com.clearscanner.app.ui.viewer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearscanner.app.R
import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.ui.home.DocumentIntentHelper
import com.clearscanner.app.ui.home.OpenPdfResult
import com.clearscanner.app.ui.theme.LocalClearScannerAccents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * In-app multi-page PDF viewer backed by Android's built-in PdfRenderer.
 * All PdfRenderer access is serialized via a Mutex, every Page is closed in finally,
 * and every rendered Bitmap is recycled cleanly when disposed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    document: ScannedDocument,
    onBack: () -> Unit,
    onExportDownloads: (ScannedDocument) -> Unit,
    externalSnackbarMessage: String? = null,
    onExternalSnackbarShown: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val accents = LocalClearScannerAccents.current

    val shareChooserTitle = stringResource(R.string.share_pdf_chooser_title)
    val noPdfViewerMsg = stringResource(R.string.snackbar_no_pdf_viewer)
    val fileMissingMsg = stringResource(R.string.snackbar_file_missing)

    val renderMutex = remember(document.id) { Mutex() }
    val isClosed = remember(document.id) { AtomicBoolean(false) }

    var pageCount by remember(document.id) { mutableIntStateOf(0) }
    var loadFailed by remember(document.id) { mutableStateOf(false) }
    var rendererHolder by remember(document.id) { mutableStateOf<PdfRendererHandle?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(document.id, document.pdfPath) {
        val file = File(document.pdfPath)
        val handle = if (file.exists() && file.length() > 0L) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                PdfRendererHandle(pfd, renderer)
            }.getOrNull()
        } else {
            null
        }

        if (handle != null) {
            isClosed.set(false)
            rendererHolder = handle
            pageCount = handle.renderer.pageCount
            loadFailed = handle.renderer.pageCount <= 0
        } else {
            loadFailed = true
        }

        onDispose {
            isClosed.set(true)
            rendererHolder = null
            runCatching {
                handle?.renderer?.close()
            }
            runCatching {
                handle?.pfd?.close()
            }
        }
    }

    LaunchedEffect(externalSnackbarMessage) {
        if (externalSnackbarMessage != null) {
            snackbarHostState.showSnackbar(externalSnackbarMessage)
            onExternalSnackbarShown()
        }
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { pageCount.coerceAtLeast(0) },
    )

    // Reset zoom smoothly whenever user changes pages.
    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3.5f)
        zoomScale = nextScale
        panOffset = if (nextScale > 1.02f) {
            Offset(panOffset.x + offsetChange.x, panOffset.y + offsetChange.y)
        } else {
            Offset.Zero
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.review_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                title = {
                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(onClick = { onExportDownloads(document) }) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = stringResource(R.string.action_save_downloads),
                            tint = accents.textAccent,
                        )
                    }
                    IconButton(
                        onClick = {
                            val ok = DocumentIntentHelper.sharePdf(context, document, shareChooserTitle)
                            if (!ok) {
                                coroutineScope.launch { snackbarHostState.showSnackbar(fileMissingMsg) }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.action_share_pdf),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = {
                            when (DocumentIntentHelper.openPdf(context, document)) {
                                OpenPdfResult.Opened -> Unit
                                OpenPdfResult.NoViewerInstalled -> {
                                    coroutineScope.launch { snackbarHostState.showSnackbar(noPdfViewerMsg) }
                                }
                                OpenPdfResult.FileMissing -> {
                                    coroutineScope.launch { snackbarHostState.showSnackbar(fileMissingMsg) }
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.action_open_external),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loadFailed -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.viewer_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                pageCount == 0 -> {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }

                else -> {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = zoomScale <= 1.05f,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (zoomScale > 1.2f) {
                                            zoomScale = 1f
                                            panOffset = Offset.Zero
                                        } else {
                                            zoomScale = 2.2f
                                        }
                                    },
                                )
                            }
                            .transformable(state = transformState),
                    ) { index ->
                        val activeHandle = rendererHolder
                        if (activeHandle != null) {
                            PdfPageBitmapView(
                                handle = activeHandle,
                                pageIndex = index,
                                renderMutex = renderMutex,
                                isClosed = isClosed,
                                zoomScale = if (index == pagerState.currentPage) zoomScale else 1f,
                                panOffset = if (index == pagerState.currentPage) panOffset else Offset.Zero,
                            )
                        }
                    }

                    if (pageCount > 1) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 20.dp),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.review_page_indicator,
                                    pagerState.currentPage + 1,
                                    pageCount,
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private class PdfRendererHandle(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
)

@Composable
private fun PdfPageBitmapView(
    handle: PdfRendererHandle,
    pageIndex: Int,
    renderMutex: Mutex,
    isClosed: AtomicBoolean,
    zoomScale: Float,
    panOffset: Offset,
) {
    var bitmap by remember(handle, pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(handle, pageIndex) {
        val rendered = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isClosed.get()) return@withLock null
                var page: PdfRenderer.Page? = null
                try {
                    page = handle.renderer.openPage(pageIndex)
                    val targetWidth = 1440
                    val scale = targetWidth.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                    val targetHeight = (page.height * scale).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                } catch (_: Throwable) {
                    null
                } finally {
                    runCatching { page?.close() }
                }
            }
        }
        bitmap = rendered
    }

    DisposableEffect(handle, pageIndex) {
        onDispose {
            bitmap?.recycle()
            bitmap = null
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        if (current != null && !current.isRecycled) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = stringResource(R.string.thumbnail_content_description),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    },
            )
        } else {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
    }
}
