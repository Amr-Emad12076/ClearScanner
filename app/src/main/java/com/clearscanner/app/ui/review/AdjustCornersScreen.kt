package com.clearscanner.app.ui.review

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clearscanner.app.R
import com.clearscanner.app.data.scanner.BitmapLoader
import com.clearscanner.app.domain.scanner.DocumentQuad
import com.clearscanner.app.domain.scanner.FitCoordinateMapper
import com.clearscanner.app.domain.scanner.NormalizedPoint
import com.clearscanner.app.domain.scanner.ViewPoint
import com.clearscanner.app.ui.scan.ScanSessionPage
import com.clearscanner.app.ui.theme.EmeraldOnDarkTextAccent
import com.clearscanner.app.ui.theme.EmeraldPrimaryDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Interactive 4-corner adjustment screen using exact 1:1 ContentScale.Fit coordinate mapping
 * and a circular 2.2x loupe magnifier with an emerald crosshair while dragging a handle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdjustCornersScreen(
    page: ScanSessionPage,
    onConfirm: (DocumentQuad) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var workingQuad by remember(page.pageId) { mutableStateOf(page.quad) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var activeHandleIndex by remember { mutableIntStateOf(-1) }
    var loupeBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Load a single screen-sized bitmap locally for the loupe magnifier and recycle on exit.
    LaunchedEffect(page.originalPath) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                BitmapLoader.decodeUprightBitmap(File(page.originalPath), maxLongEdge = 1200)
            }.getOrNull()
        }
        loupeBitmap = loaded
    }

    DisposableEffect(Unit) {
        onDispose {
            loupeBitmap?.recycle()
            loupeBitmap = null
        }
    }

    val mapper = remember(page.originalWidth, page.originalHeight, containerSize) {
        FitCoordinateMapper(
            imageWidth = page.originalWidth.toFloat(),
            imageHeight = page.originalHeight.toFloat(),
            containerWidth = containerSize.width.toFloat(),
            containerHeight = containerSize.height.toFloat(),
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color(0xFF0A0E10),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.delete_dialog_cancel),
                            tint = Color.White,
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.adjust_corners_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                },
                actions = {
                    TextButton(
                        onClick = {
                            workingQuad = if (workingQuad == page.autoDetectedQuad) {
                                DocumentQuad.FULL_FRAME
                            } else {
                                page.autoDetectedQuad
                            }
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.adjust_corners_reset),
                            color = EmeraldOnDarkTextAccent,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF111618),
                    titleContentColor = Color.White,
                ),
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF111618))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.adjust_corners_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { onConfirm(workingQuad.clamped()) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimaryDark,
                            contentColor = Color(0xFF042F22),
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.adjust_corners_done))
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .onSizeChanged { containerSize = it },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(page.originalPath))
                    .build(),
                contentDescription = stringResource(R.string.thumbnail_content_description),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(mapper) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val corners = workingQuad.asList().map(mapper::normalizedToView)
                                val hitIndex = corners.indices.minByOrNull { idx ->
                                    hypot(corners[idx].x - startOffset.x, corners[idx].y - startOffset.y)
                                } ?: -1
                                if (hitIndex >= 0) {
                                    val dist = hypot(
                                        corners[hitIndex].x - startOffset.x,
                                        corners[hitIndex].y - startOffset.y,
                                    )
                                    activeHandleIndex = if (dist <= 64.dp.toPx()) hitIndex else -1
                                }
                            },
                            onDrag = { change, _ ->
                                if (activeHandleIndex !in 0..3) return@detectDragGestures
                                change.consume()
                                val normalized = mapper.viewToNormalized(
                                    ViewPoint(change.position.x, change.position.y),
                                )
                                workingQuad = updateCorner(workingQuad, activeHandleIndex, normalized)
                            },
                            onDragEnd = { activeHandleIndex = -1 },
                            onDragCancel = { activeHandleIndex = -1 },
                        )
                    },
            ) {
                val tl = mapper.normalizedToView(workingQuad.topLeft)
                val tr = mapper.normalizedToView(workingQuad.topRight)
                val br = mapper.normalizedToView(workingQuad.bottomRight)
                val bl = mapper.normalizedToView(workingQuad.bottomLeft)
                val points = listOf(tl, tr, br, bl)

                val quadPath = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(
                    path = quadPath,
                    color = EmeraldPrimaryDark.copy(alpha = 0.16f),
                )
                drawPath(
                    path = quadPath,
                    color = EmeraldOnDarkTextAccent,
                    style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                points.forEachIndexed { idx, pt ->
                    val isActive = idx == activeHandleIndex
                    val outerRadius = if (isActive) 15.dp.toPx() else 12.dp.toPx()
                    drawCircle(
                        color = EmeraldPrimaryDark.copy(alpha = 0.9f),
                        radius = outerRadius,
                        center = Offset(pt.x, pt.y),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = outerRadius - 3.dp.toPx(),
                        center = Offset(pt.x, pt.y),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                // Circular 2.2x Loupe Magnifier while dragging a corner
                val srcBmp = loupeBitmap
                if (activeHandleIndex in 0..3 && srcBmp != null) {
                    val activeNorm = workingQuad.asList()[activeHandleIndex]
                    val activeView = points[activeHandleIndex]
                    val loupeRadius = 52.dp.toPx()
                    val loupeCenter = Offset(
                        x = activeView.x.coerceIn(loupeRadius + 8.dp.toPx(), size.width - loupeRadius - 8.dp.toPx()),
                        y = (activeView.y - loupeRadius - 38.dp.toPx())
                            .let { if (it < loupeRadius) activeView.y + loupeRadius + 38.dp.toPx() else it }
                            .coerceIn(loupeRadius, size.height - loupeRadius),
                    )

                    val cropHalfSizePx = (minOf(srcBmp.width, srcBmp.height) * 0.09f).roundToInt().coerceAtLeast(24)
                    val cx = (activeNorm.x * srcBmp.width).roundToInt()
                    val cy = (activeNorm.y * srcBmp.height).roundToInt()

                    val srcLeft = (cx - cropHalfSizePx).coerceIn(0, (srcBmp.width - 1).coerceAtLeast(0))
                    val srcTop = (cy - cropHalfSizePx).coerceIn(0, (srcBmp.height - 1).coerceAtLeast(0))
                    val srcWidth = (cropHalfSizePx * 2).coerceAtMost(srcBmp.width - srcLeft).coerceAtLeast(1)
                    val srcHeight = (cropHalfSizePx * 2).coerceAtMost(srcBmp.height - srcTop).coerceAtLeast(1)

                    val clipCircle = Path().apply {
                        addOval(
                            androidx.compose.ui.geometry.Rect(
                                left = loupeCenter.x - loupeRadius,
                                top = loupeCenter.y - loupeRadius,
                                right = loupeCenter.x + loupeRadius,
                                bottom = loupeCenter.y + loupeRadius,
                            ),
                        )
                    }

                    drawCircle(
                        color = Color(0xFF111618),
                        radius = loupeRadius + 2.dp.toPx(),
                        center = loupeCenter,
                    )
                    clipPath(clipCircle) {
                        drawImage(
                            image = srcBmp.asImageBitmap(),
                            srcOffset = IntOffset(srcLeft, srcTop),
                            srcSize = IntSize(srcWidth, srcHeight),
                            dstOffset = IntOffset(
                                (loupeCenter.x - loupeRadius).roundToInt(),
                                (loupeCenter.y - loupeRadius).roundToInt(),
                            ),
                            dstSize = IntSize(
                                (loupeRadius * 2f).roundToInt(),
                                (loupeRadius * 2f).roundToInt(),
                            ),
                        )
                    }
                    // Emerald crosshair
                    val crossLen = 10.dp.toPx()
                    drawLine(
                        color = EmeraldOnDarkTextAccent,
                        start = Offset(loupeCenter.x - crossLen, loupeCenter.y),
                        end = Offset(loupeCenter.x + crossLen, loupeCenter.y),
                        strokeWidth = 2.dp.toPx(),
                    )
                    drawLine(
                        color = EmeraldOnDarkTextAccent,
                        start = Offset(loupeCenter.x, loupeCenter.y - crossLen),
                        end = Offset(loupeCenter.x, loupeCenter.y + crossLen),
                        strokeWidth = 2.dp.toPx(),
                    )
                    drawCircle(
                        color = EmeraldOnDarkTextAccent,
                        radius = loupeRadius,
                        center = loupeCenter,
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                }
            }
        }
    }
}

private fun updateCorner(quad: DocumentQuad, index: Int, newPoint: NormalizedPoint): DocumentQuad =
    when (index) {
        0 -> quad.copy(topLeft = newPoint)
        1 -> quad.copy(topRight = newPoint)
        2 -> quad.copy(bottomRight = newPoint)
        3 -> quad.copy(bottomLeft = newPoint)
        else -> quad
    }
