package com.clearscanner.app.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clearscanner.app.R
import com.clearscanner.app.domain.scanner.ScanFilter
import com.clearscanner.app.ui.scan.ScanSessionEvent
import com.clearscanner.app.ui.scan.ScanSessionViewModel
import com.clearscanner.app.ui.theme.LocalClearScannerAccents
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    sessionViewModel: ScanSessionViewModel,
    onAddPage: () -> Unit,
    onAdjustCorners: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val accents = LocalClearScannerAccents.current
    val snackbarHostState = remember { SnackbarHostState() }

    val titlePrefix = stringResource(R.string.default_document_title_prefix)
    val saveFailedMsg = stringResource(R.string.snackbar_save_failed)
    val captureFailedMsg = stringResource(R.string.camera_capture_failed)

    var showTitleDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var titleDraft by remember { mutableStateOf("") }

    val pagerState = rememberPagerState(
        initialPage = uiState.activePageIndex.coerceIn(0, (uiState.pages.size - 1).coerceAtLeast(0)),
        pageCount = { uiState.pages.size },
    )

    LaunchedEffect(pagerState.currentPage) {
        if (uiState.pages.isNotEmpty()) {
            sessionViewModel.setActivePageIndex(pagerState.currentPage)
        }
    }

    LaunchedEffect(uiState.activePageIndex, uiState.pages.size) {
        if (uiState.pages.isNotEmpty()) {
            val safeTarget = uiState.activePageIndex.coerceIn(0, uiState.pages.lastIndex)
            if (pagerState.currentPage != safeTarget) {
                pagerState.scrollToPage(safeTarget)
            }
        }
    }

    LaunchedEffect(sessionViewModel) {
        sessionViewModel.events.collect { event ->
            when (event) {
                ScanSessionEvent.SaveFailed -> snackbarHostState.showSnackbar(saveFailedMsg)
                ScanSessionEvent.CaptureFailed -> snackbarHostState.showSnackbar(captureFailedMsg)
                else -> Unit
            }
        }
    }

    val activePage = uiState.activePage
    val controlsEnabled = !uiState.isProcessing && !uiState.isSaving

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { showDiscardDialog = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.review_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                },
                title = {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                titleDraft = uiState.documentTitle
                                showTitleDialog = true
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = uiState.documentTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.review_edit_title),
                            tint = accents.textAccent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Unclipped horizontal scrollable filter strip with generous 16dp edge padding.
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(ScanFilter.entries) { filter ->
                            val selected = activePage?.filter == filter
                            val (labelRes, filterIcon) = when (filter) {
                                ScanFilter.ORIGINAL -> R.string.filter_original to Icons.Rounded.Image
                                ScanFilter.MAGIC_COLOR -> R.string.filter_magic_color to Icons.Rounded.AutoFixHigh
                                ScanFilter.SHARP_BW -> R.string.filter_sharp_bw to Icons.Rounded.Contrast
                                ScanFilter.GRAYSCALE -> R.string.filter_grayscale to Icons.Rounded.FilterBAndW
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { sessionViewModel.setFilterForActivePage(filter) },
                                label = {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        maxLines = 1,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (selected) Icons.Rounded.Check else filterIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                enabled = controlsEnabled,
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedLeadingIconColor = accents.textAccent,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }

                        if (uiState.pages.size > 1 && activePage != null) {
                            item {
                                TextButton(
                                    onClick = {
                                        sessionViewModel.applyFilterToAllPages(
                                            filter = activePage.filter,
                                            highContrast = activePage.highContrast,
                                        )
                                    },
                                    enabled = controlsEnabled,
                                ) {
                                    Text(
                                        text = stringResource(R.string.review_apply_all),
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = accents.textAccent,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    // Row 1: Modern vertical icon-above-label tool strip (zero truncation).
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ReviewToolItem(
                            icon = Icons.Rounded.AutoFixHigh,
                            label = stringResource(R.string.review_tool_enhance),
                            enabled = activePage != null && controlsEnabled,
                            tint = if (activePage?.highContrast == true) accents.textAccent else MaterialTheme.colorScheme.onSurface,
                            highlighted = activePage?.highContrast == true,
                            onClick = sessionViewModel::toggleHighContrastForActivePage,
                            modifier = Modifier.weight(1f),
                        )
                        ReviewToolItem(
                            icon = Icons.Rounded.Crop,
                            label = stringResource(R.string.review_tool_corners),
                            enabled = activePage != null && controlsEnabled,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onAdjustCorners,
                            modifier = Modifier.weight(1f),
                        )
                        ReviewToolItem(
                            icon = Icons.AutoMirrored.Rounded.RotateRight,
                            label = stringResource(R.string.review_tool_rotate),
                            enabled = activePage != null && controlsEnabled,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = sessionViewModel::rotateActivePage90,
                            modifier = Modifier.weight(1f),
                        )
                        ReviewToolItem(
                            icon = Icons.Rounded.AddPhotoAlternate,
                            label = stringResource(R.string.review_tool_add),
                            enabled = controlsEnabled,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onAddPage,
                            modifier = Modifier.weight(1f),
                        )
                        ReviewToolItem(
                            icon = Icons.Rounded.DeleteOutline,
                            label = stringResource(R.string.review_tool_delete),
                            enabled = activePage != null && controlsEnabled,
                            tint = MaterialTheme.colorScheme.error,
                            onClick = {
                                val nowEmpty = sessionViewModel.deleteActivePage()
                                if (nowEmpty) {
                                    onDiscard()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Row 2: Full-width Emerald Primary Pill Button (Save PDF).
                    Button(
                        onClick = { sessionViewModel.saveDocument(titlePrefix) },
                        enabled = uiState.pages.isNotEmpty() && controlsEnabled,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(50.dp),
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.review_creating_pdf),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.review_save_pdf),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (uiState.pages.isNotEmpty()) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    pageSpacing = 12.dp,
                ) { index ->
                    val page = uiState.pages[index]
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(File(page.renderedPath))
                                .memoryCacheKey("${page.pageId}_${page.renderVersion}")
                                .diskCacheKey("${page.pageId}_${page.renderVersion}")
                                .crossfade(true)
                                .build(),
                            contentDescription = stringResource(R.string.thumbnail_content_description),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }

                if (uiState.pages.size > 1) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            IconButton(
                                onClick = { sessionViewModel.moveActivePage(-1) },
                                enabled = uiState.activePageIndex > 0 && controlsEnabled,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.review_move_page_prev),
                                    tint = if (uiState.activePageIndex > 0) accents.textAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = stringResource(
                                    R.string.review_page_indicator,
                                    uiState.activePageIndex + 1,
                                    uiState.pages.size,
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            IconButton(
                                onClick = { sessionViewModel.moveActivePage(1) },
                                enabled = uiState.activePageIndex < uiState.pages.lastIndex && controlsEnabled,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.review_move_page_next),
                                    tint = if (uiState.activePageIndex < uiState.pages.lastIndex) accents.textAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.processing_page),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }
        }
    }

    if (showTitleDialog) {
        AlertDialog(
            onDismissRequest = { showTitleDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.review_title_dialog_heading),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        sessionViewModel.updateTitle(titleDraft)
                        showTitleDialog = false
                    },
                    enabled = titleDraft.trim().isNotEmpty(),
                ) {
                    Text(
                        text = stringResource(R.string.review_title_save),
                        color = accents.textAccent,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showTitleDialog = false }) {
                    Text(
                        text = stringResource(R.string.delete_dialog_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.review_discard_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.review_discard_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDiscard()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.review_discard_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(
                        text = stringResource(R.string.delete_dialog_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

@Composable
private fun ReviewToolItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    } else {
        Color.Transparent
    }
    val effectiveTint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = effectiveTint,
            maxLines = 1,
        )
    }
}
