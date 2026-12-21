package com.clearscanner.app.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clearscanner.app.R
import com.clearscanner.app.data.scanner.OpenCvDocumentProcessor
import com.clearscanner.app.domain.scanner.DocumentQuad
import com.clearscanner.app.domain.scanner.FillCenterCoordinateMapper
import com.clearscanner.app.domain.scanner.QuadStabilityTracker
import com.clearscanner.app.ui.scan.ScanSessionEvent
import com.clearscanner.app.ui.scan.ScanSessionViewModel
import com.clearscanner.app.ui.theme.EmeraldOnDarkTextAccent
import com.clearscanner.app.ui.theme.EmeraldPrimaryDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private enum class FlashCycleMode(val cameraXMode: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF),
    AUTO(ImageCapture.FLASH_MODE_AUTO),
    ON(ImageCapture.FLASH_MODE_ON),
}

@Composable
fun CameraScreen(
    sessionViewModel: ScanSessionViewModel,
    openCvProcessor: OpenCvDocumentProcessor,
    onClose: () -> Unit,
    onOpenReview: () -> Unit,
    onImportGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sessionState by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val titlePrefix = stringResource(R.string.default_document_title_prefix)
    val captureFailedMsg = stringResource(R.string.camera_capture_failed)
    val initFailedMsg = stringResource(R.string.camera_init_failed)
    val engineUnavailableMsg = stringResource(R.string.scanner_engine_unavailable)
    val importFailedMsg = stringResource(R.string.import_failed)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        sessionViewModel.ensureSessionStarted(titlePrefix)
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(sessionViewModel) {
        sessionViewModel.events.collect { event ->
            when (event) {
                ScanSessionEvent.CaptureFailed -> snackbarHostState.showSnackbar(captureFailedMsg)
                ScanSessionEvent.EngineUnavailable -> snackbarHostState.showSnackbar(engineUnavailableMsg)
                ScanSessionEvent.ImportFailed -> snackbarHostState.showSnackbar(importFailedMsg)
                else -> Unit
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0E10)),
    ) {
        if (!hasCameraPermission) {
            CameraPermissionRationale(
                onGrantClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettingsClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                    context.startActivity(intent)
                },
                onImportGalleryClick = onImportGallery,
                onCloseClick = onClose,
            )
        } else {
            CameraCaptureContent(
                sessionViewModel = sessionViewModel,
                openCvProcessor = openCvProcessor,
                pageCount = sessionState.pages.size,
                lastThumbnailPath = sessionState.pages.lastOrNull()?.renderedPath,
                lastThumbnailVersion = sessionState.pages.lastOrNull()?.renderVersion ?: 0L,
                isProcessing = sessionState.isProcessing,
                capturePreviewPath = sessionState.lastCapturedPreviewPath,
                capturePreviewVersion = sessionState.lastCapturedPreviewVersion,
                titlePrefix = titlePrefix,
                onClose = onClose,
                onOpenReview = onOpenReview,
                onImportGallery = onImportGallery,
                onCameraError = {
                    snackbarHostState.showSnackbar(initFailedMsg)
                },
                onCaptureError = {
                    snackbarHostState.showSnackbar(captureFailedMsg)
                },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 112.dp),
        )
    }
}

@Composable
private fun CameraPermissionRationale(
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onImportGalleryClick: () -> Unit,
    onCloseClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
        ) {
            IconButton(onClick = onCloseClick) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.camera_close),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.CameraAlt,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = EmeraldOnDarkTextAccent,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = stringResource(R.string.camera_permission_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.camera_permission_rationale),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(28.dp))

        Button(
            onClick = onGrantClick,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(text = stringResource(R.string.camera_permission_grant))
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onOpenSettingsClick,
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(
                text = stringResource(R.string.camera_permission_settings),
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onImportGalleryClick,
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.PhotoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_import_gallery),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CameraCaptureContent(
    sessionViewModel: ScanSessionViewModel,
    openCvProcessor: OpenCvDocumentProcessor,
    pageCount: Int,
    lastThumbnailPath: String?,
    lastThumbnailVersion: Long,
    isProcessing: Boolean,
    capturePreviewPath: String?,
    capturePreviewVersion: Long,
    titlePrefix: String,
    onClose: () -> Unit,
    onOpenReview: () -> Unit,
    onImportGallery: () -> Unit,
    onCameraError: suspend () -> Unit,
    onCaptureError: suspend () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val stabilityTracker = remember { QuadStabilityTracker() }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var flashMode by remember { mutableStateOf(FlashCycleMode.OFF) }
    // Strict default: Manual capture (Auto OFF by default).
    var isAutoModeEnabled by remember { mutableStateOf(false) }
    var isTakingPicture by remember { mutableStateOf(false) }

    var previewContainerSize by remember { mutableStateOf(IntSize.Zero) }
    var analyzerUprightWidth by remember { mutableIntStateOf(0) }
    var analyzerUprightHeight by remember { mutableIntStateOf(0) }
    var smoothedQuad by remember { mutableStateOf<DocumentQuad?>(null) }
    var stabilityProgress by remember { mutableFloatStateOf(0f) }

    var focusRingPosition by remember { mutableStateOf<Offset?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }

    val currentAutoEnabled by rememberUpdatedState(isAutoModeEnabled)
    val currentBusy by rememberUpdatedState(isTakingPicture || isProcessing || capturePreviewPath != null)
    val currentTitlePrefix by rememberUpdatedState(titlePrefix)
    val currentImageCapture by rememberUpdatedState(imageCapture)
    val currentIsTakingPicture by rememberUpdatedState(isTakingPicture)
    val currentIsProcessing by rememberUpdatedState(isProcessing)
    val currentSmoothedQuad by rememberUpdatedState(smoothedQuad)

    val triggerCapture: () -> Unit = remember {
        {
            val cap = currentImageCapture
            if (cap != null && !currentIsTakingPicture && !currentIsProcessing) {
                isTakingPicture = true
                val tempFile = sessionViewModel.newTempCaptureFile(currentTitlePrefix)
                val quadSnapshot = currentSmoothedQuad
                stabilityTracker.notifyManualCapture(System.currentTimeMillis())
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

                val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                cap.takePicture(
                    outputOptions,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            isTakingPicture = false
                            sessionViewModel.addCapturedPhoto(
                                tempPhotoFile = tempFile,
                                hintedQuad = quadSnapshot,
                                titlePrefix = currentTitlePrefix,
                            )
                        }

                        override fun onError(exception: ImageCaptureException) {
                            tempFile.delete()
                            isTakingPicture = false
                            coroutineScope.launch { onCaptureError() }
                        }
                    },
                )
            }
        }
    }
    val currentTriggerCapture by rememberUpdatedState(triggerCapture)

    LaunchedEffect(flashMode, imageCapture) {
        imageCapture?.flashMode = flashMode.cameraXMode
    }

    LaunchedEffect(focusRingPosition) {
        if (focusRingPosition != null) {
            delay(750L)
            focusRingPosition = null
        }
    }

    LaunchedEffect(isAutoModeEnabled) {
        stabilityTracker.reset()
        stabilityProgress = 0f
    }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(flashMode.cameraXMode)
                    .build()
                imageCapture = capture

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        val plane = imageProxy.planes.firstOrNull()
                        if (plane != null) {
                            val buffer = plane.buffer
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)

                            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
                            val uprightW = if (rotationDegrees == 90 || rotationDegrees == 270) {
                                imageProxy.height
                            } else {
                                imageProxy.width
                            }
                            val uprightH = if (rotationDegrees == 90 || rotationDegrees == 270) {
                                imageProxy.width
                            } else {
                                imageProxy.height
                            }

                            val detected = openCvProcessor.detectQuadFromLuma(
                                yBytes = bytes,
                                width = imageProxy.width,
                                height = imageProxy.height,
                                rowStride = plane.rowStride,
                                rotationDegrees = rotationDegrees,
                            )

                            val now = System.currentTimeMillis()
                            val stability = stabilityTracker.update(detected, now)

                            ContextCompat.getMainExecutor(context).execute {
                                analyzerUprightWidth = uprightW
                                analyzerUprightHeight = uprightH
                                smoothedQuad = stability.smoothedQuad
                                stabilityProgress = if (currentAutoEnabled) stability.stabilityProgress else 0f
                                if (currentAutoEnabled && stability.shouldAutoCapture && !currentBusy) {
                                    currentTriggerCapture()
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        // Never crash analyzer thread on transient frame errors.
                    } finally {
                        // Mandatory CameraX resource release.
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture,
                    analysis,
                )
            } catch (_: Throwable) {
                coroutineScope.launch { onCameraError() }
            }
        }
        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching {
                cameraProviderFuture.get().unbindAll()
            }
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { previewContainerSize = it }
            .pointerInput(camera) {
                detectTapGestures { offset ->
                    val activeCam = camera ?: return@detectTapGestures
                    focusRingPosition = offset
                    val factory = previewView.meteringPointFactory
                    val point = factory.createPoint(offset.x, offset.y)
                    val action = FocusMeteringAction.Builder(
                        point,
                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                    )
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build()
                    activeCam.cameraControl.startFocusAndMetering(action)
                }
            }
            .pointerInput(camera) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    val activeCam = camera ?: return@detectTransformGestures
                    val zoomState = activeCam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                    val target = (zoomState.zoomRatio * zoomChange)
                        .coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
                    activeCam.cameraControl.setZoomRatio(target)
                    zoomRatio = target
                }
            },
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        // Subtle live emerald quad overlay ONLY when a confident 4-corner quad is detected.
        val activeQuad = smoothedQuad
        if (activeQuad != null && previewContainerSize.width > 0 && previewContainerSize.height > 0 &&
            analyzerUprightWidth > 0 && analyzerUprightHeight > 0 && capturePreviewPath == null
        ) {
            val mapper = remember(
                analyzerUprightWidth,
                analyzerUprightHeight,
                previewContainerSize,
            ) {
                FillCenterCoordinateMapper(
                    uprightImageWidth = analyzerUprightWidth.toFloat(),
                    uprightImageHeight = analyzerUprightHeight.toFloat(),
                    containerWidth = previewContainerSize.width.toFloat(),
                    containerHeight = previewContainerSize.height.toFloat(),
                )
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val tl = mapper.normalizedToView(activeQuad.topLeft)
                val tr = mapper.normalizedToView(activeQuad.topRight)
                val br = mapper.normalizedToView(activeQuad.bottomRight)
                val bl = mapper.normalizedToView(activeQuad.bottomLeft)

                val quadPath = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(
                    path = quadPath,
                    color = EmeraldPrimaryDark.copy(alpha = 0.14f),
                )
                drawPath(
                    path = quadPath,
                    color = EmeraldOnDarkTextAccent,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                listOf(tl, tr, br, bl).forEach { pt ->
                    drawCircle(
                        color = EmeraldOnDarkTextAccent,
                        radius = 7.dp.toPx(),
                        center = Offset(pt.x, pt.y),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.dp.toPx(),
                        center = Offset(pt.x, pt.y),
                    )
                }
            }
        }

        // Animated tap-to-focus emerald ring
        focusRingPosition?.let { pos ->
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = EmeraldOnDarkTextAccent,
                    radius = 28.dp.toPx(),
                    center = pos,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Top controls bar matching BRAND_MOCKUP.jpg: Close, Flash cycle, Gallery, and tucked Auto toggle (OFF default)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.camera_close),
                    tint = Color.White,
                )
            }

            IconButton(
                onClick = {
                    flashMode = when (flashMode) {
                        FlashCycleMode.OFF -> FlashCycleMode.AUTO
                        FlashCycleMode.AUTO -> FlashCycleMode.ON
                        FlashCycleMode.ON -> FlashCycleMode.OFF
                    }
                },
            ) {
                val (flashIcon, flashDesc) = when (flashMode) {
                    FlashCycleMode.OFF -> Icons.Outlined.FlashOff to R.string.camera_flash_off
                    FlashCycleMode.AUTO -> Icons.Outlined.FlashAuto to R.string.camera_flash_auto
                    FlashCycleMode.ON -> Icons.Outlined.FlashOn to R.string.camera_flash_on
                }
                Icon(
                    imageVector = flashIcon,
                    contentDescription = stringResource(flashDesc),
                    tint = if (flashMode == FlashCycleMode.OFF) Color.White else EmeraldOnDarkTextAccent,
                )
            }

            IconButton(
                onClick = onImportGallery,
                enabled = !isProcessing && !isTakingPicture,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = stringResource(R.string.camera_gallery),
                    tint = Color.White,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Compact "تلقائي" (Auto) pill switch tucked in top-far corner (OFF by default)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF182024).copy(alpha = 0.84f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isAutoModeEnabled) EmeraldOnDarkTextAccent else Color.White.copy(alpha = 0.2f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.camera_auto_toggle),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = if (isAutoModeEnabled) EmeraldOnDarkTextAccent else Color.White,
                    )
                    Switch(
                        checked = isAutoModeEnabled,
                        onCheckedChange = { isAutoModeEnabled = it },
                        modifier = Modifier.scale(0.75f),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = EmeraldPrimaryDark,
                            uncheckedThumbColor = Color(0xFFCBD5E1),
                            uncheckedTrackColor = Color(0xFF334155),
                        ),
                    )
                }
            }
        }

        // Subtle zoom pill when zoomed in
        if (zoomRatio > 1.05f && capturePreviewPath == null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 128.dp),
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.55f),
            ) {
                Text(
                    text = stringResource(R.string.zoom_level, zoomRatio),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        // Bottom shutter bar matching BRAND_MOCKUP.jpg
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Left: Last captured thumbnail (opens Review) or Gallery Import when empty
            Box(
                modifier = Modifier.width(88.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (pageCount > 0 && lastThumbnailPath != null) {
                    val thumbFile = remember(lastThumbnailPath) { File(lastThumbnailPath) }
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(thumbFile)
                            .memoryCacheKey("cam_thumb_${pageCount}_$lastThumbnailVersion")
                            .diskCacheKey("cam_thumb_${pageCount}_$lastThumbnailVersion")
                            .crossfade(true)
                            .build(),
                        contentDescription = stringResource(R.string.thumbnail_content_description),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(2.dp, EmeraldOnDarkTextAccent, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenReview),
                    )
                } else {
                    Surface(
                        onClick = onImportGallery,
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF182024).copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = stringResource(R.string.camera_gallery),
                            tint = Color.White,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            // Center: Prominent circular white shutter button with emerald outer ring + stability arc
            val shutterDesc = stringResource(R.string.camera_shutter)
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .semantics {
                        contentDescription = shutterDesc
                        role = Role.Button
                    }
                    .clickable(
                        enabled = !isTakingPicture && !isProcessing && capturePreviewPath == null,
                        onClick = triggerCapture,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = EmeraldPrimaryDark.copy(alpha = 0.45f),
                        style = Stroke(width = 4.dp.toPx()),
                    )
                    if (isAutoModeEnabled && stabilityProgress > 0f) {
                        drawArc(
                            color = EmeraldOnDarkTextAccent,
                            startAngle = -90f,
                            sweepAngle = 360f * stabilityProgress,
                            useCenter = false,
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                            size = Size(size.width, size.height),
                        )
                    } else {
                        drawCircle(
                            color = EmeraldOnDarkTextAccent,
                            style = Stroke(width = 3.dp.toPx()),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(if (isTakingPicture || isProcessing) Color(0xFFD1FAE5) else Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isTakingPicture || isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = EmeraldPrimaryDark,
                        )
                    }
                }
            }

            // Right: "صفحة N" pill button opening Review (balanced empty space when 0 pages)
            Box(
                modifier = Modifier.width(88.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (pageCount > 0) {
                    Surface(
                        onClick = onOpenReview,
                        shape = RoundedCornerShape(999.dp),
                        color = EmeraldPrimaryDark,
                    ) {
                        Text(
                            text = pluralStringResource(R.plurals.camera_pages_pill, pageCount, pageCount),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF042F22),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // 0.5-second (500ms) capture confirmation preview overlay
        AnimatedVisibility(
            visible = capturePreviewPath != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            capturePreviewPath?.let { path ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0A0E10)),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(File(path))
                            .memoryCacheKey("shot_preview_$capturePreviewVersion")
                            .build(),
                        contentDescription = stringResource(R.string.thumbnail_content_description),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(20.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(2.dp, EmeraldOnDarkTextAccent, RoundedCornerShape(12.dp)),
                    )
                }
            }
        }
    }
}
