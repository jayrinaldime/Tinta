package com.tinta.feature.slideshow

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem

/**
 * Main **Slideshow** queue screen:
 * - Header with active/total pill, 6-segment active bar, and **Full Screen ⤢** button.
 * - Unlimited 2-column `LazyVerticalGrid` highlighting slots `01`–`06` in amber and displaying
 *   a *"Standby · Drag into top 6 to upload"* divider before slot `07+`.
 * - Press-and-hold drag-to-reorder with haptic feedback and lift animation.
 * - **Switch Every** picker card with preset chips and clamped Custom H/M/S inputs.
 * - Equal 50/50 **Stop** and **Review & Upload** buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideshowScreen(
    uiState: SlideshowUiState,
    thumbnails: Map<String, Bitmap>,
    onMoveSlide: (fromIndex: Int, toIndex: Int) -> Unit,
    onDeleteSlide: (slideId: String) -> Unit,
    onDuplicateSlide: (slideId: String) -> Unit = {},
    onEditSlide: (SlideItem) -> Unit,
    onRenderFullscreenSlide: (suspend (SlideItem) -> Bitmap?)? = null,
    onOpenFullscreen: (index: Int) -> Unit,
    onCloseFullscreen: () -> Unit,
    onSelectPresetInterval: (Int) -> Unit,
    onSelectCustomIntervalMode: () -> Unit,
    onCustomHmsChange: (hours: Int, minutes: Int, seconds: Int) -> Unit,
    onAddPhotos: () -> Unit,
    onNewSlide: () -> Unit = onAddPhotos,
    onPlayStoredSlideshow: () -> Unit = {},
    onStopSlideshow: () -> Unit,
    onReviewAndUpload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val itemBounds = remember { mutableMapOf<String, Rect>() }
    var draggingSlideId by remember { mutableStateOf<String?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var dragAnchorIndex by remember { mutableIntStateOf(-1) }
    var showIntervalSheet by remember { mutableStateOf(false) }

    val activeSlots = uiState.activeSlides
    val standbySlots = uiState.standbySlides
    val hasSlides = uiState.slides.isNotEmpty()
    val disabledIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + active count pill + 6-segment bar
            item(span = { GridItemSpan(maxLineSpan) }, key = "queue_header") {
                QueueHeader(
                    activeCount = uiState.activeCount,
                    totalCount = uiState.totalCount,
                    maxActiveSlots = uiState.maxActiveSlots,
                )
            }

            if (uiState.slides.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty_queue") {
                    EmptyQueueCard(onAddPhotos = onAddPhotos)
                }
            } else {
                // Active slides (01..06)
                itemsIndexed(
                    items = activeSlots,
                    key = { _, slide -> slide.id },
                ) { index, slide ->
                    val isDragging = draggingSlideId == slide.id
                    QueueSlideCard(
                        slide = slide,
                        slotNumber = index + 1,
                        isActive = true,
                        orientation = uiState.orientation,
                        thumbnail = thumbnails[slide.id],
                        isDragging = isDragging,
                        dragOffsetX = if (isDragging) dragOffsetX else 0f,
                        dragOffsetY = if (isDragging) dragOffsetY else 0f,
                        onBoundsChanged = { rect -> itemBounds[slide.id] = rect },
                        onTap = { onOpenFullscreen(index) },
                        onDuplicate = { onDuplicateSlide(slide.id) },
                        onEdit = { onEditSlide(slide) },
                        onDelete = { onDeleteSlide(slide.id) },
                        onDragStart = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            draggingSlideId = slide.id
                            dragAnchorIndex = index
                            dragOffsetX = 0f
                            dragOffsetY = 0f
                        },
                        onDragDelta = { dx, dy ->
                            dragOffsetX += dx
                            dragOffsetY += dy
                            val currentRect = itemBounds[slide.id] ?: return@QueueSlideCard
                            val cx = currentRect.center.x + dragOffsetX
                            val cy = currentRect.center.y + dragOffsetY
                            val targetId =
                                itemBounds.entries
                                    .firstOrNull { (id, rect) ->
                                        id != slide.id && rect.contains(Offset(cx, cy))
                                    }?.key
                            if (targetId != null) {
                                val targetIndex = uiState.slides.indexOfFirst { it.id == targetId }
                                if (targetIndex >= 0 && dragAnchorIndex >= 0 && targetIndex != dragAnchorIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveSlide(dragAnchorIndex, targetIndex)
                                    dragAnchorIndex = targetIndex
                                    dragOffsetX = 0f
                                    dragOffsetY = 0f
                                }
                            }
                        },
                        onDragEnd = {
                            draggingSlideId = null
                            dragAnchorIndex = -1
                            dragOffsetX = 0f
                            dragOffsetY = 0f
                        },
                    )
                }

                // Standby divider (only when > maxActiveSlots)
                if (standbySlots.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "standby_divider") {
                        StandbyDivider(standbyCount = standbySlots.size, maxActiveSlots = uiState.maxActiveSlots)
                    }

                    itemsIndexed(
                        items = standbySlots,
                        key = { _, slide -> slide.id },
                    ) { standbyIdx, slide ->
                        val globalIndex = uiState.maxActiveSlots + standbyIdx
                        val isDragging = draggingSlideId == slide.id
                        QueueSlideCard(
                            slide = slide,
                            slotNumber = globalIndex + 1,
                            isActive = false,
                            orientation = uiState.orientation,
                            thumbnail = thumbnails[slide.id],
                            isDragging = isDragging,
                            dragOffsetX = if (isDragging) dragOffsetX else 0f,
                            dragOffsetY = if (isDragging) dragOffsetY else 0f,
                            onBoundsChanged = { rect -> itemBounds[slide.id] = rect },
                            onTap = { onOpenFullscreen(globalIndex) },
                            onDuplicate = { onDuplicateSlide(slide.id) },
                            onEdit = { onEditSlide(slide) },
                            onDelete = { onDeleteSlide(slide.id) },
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                draggingSlideId = slide.id
                                dragAnchorIndex = globalIndex
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                            },
                            onDragDelta = { dx, dy ->
                                dragOffsetX += dx
                                dragOffsetY += dy
                                val currentRect = itemBounds[slide.id] ?: return@QueueSlideCard
                                val cx = currentRect.center.x + dragOffsetX
                                val cy = currentRect.center.y + dragOffsetY
                                val targetId =
                                    itemBounds.entries
                                        .firstOrNull { (id, rect) ->
                                            id != slide.id && rect.contains(Offset(cx, cy))
                                        }?.key
                                if (targetId != null) {
                                    val targetIndex = uiState.slides.indexOfFirst { it.id == targetId }
                                    if (targetIndex >= 0 && dragAnchorIndex >= 0 && targetIndex != dragAnchorIndex) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onMoveSlide(dragAnchorIndex, targetIndex)
                                        dragAnchorIndex = targetIndex
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                    }
                                }
                            },
                            onDragEnd = {
                                draggingSlideId = null
                                dragAnchorIndex = -1
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                            },
                        )
                    }
                }
            }
        }

        // Docked Option 4 Slideshow bottom action bar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { showIntervalSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.height(40.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = "Switch interval",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = SwitchIntervalPresets.formatDurationShort(uiState.switchIntervalSec),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                IconButton(
                    onClick = onNewSlide,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
                        contentDescription = "New slide in Studio",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = { onOpenFullscreen(0) },
                    enabled = hasSlides,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInFull,
                        contentDescription = "Open full screen preview",
                        tint = if (hasSlides) MaterialTheme.colorScheme.onSurface else disabledIconTint,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(MaterialTheme.colorScheme.outline),
                )
                Surface(
                    onClick = onPlayStoredSlideshow,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play stored slides on display",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Surface(
                    onClick = onStopSlideshow,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop slideshow",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Surface(
                    onClick = onReviewAndUpload,
                    enabled = hasSlides,
                    shape = RoundedCornerShape(12.dp),
                    color =
                        if (hasSlides) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Upload,
                            contentDescription = "Upload slideshow",
                            tint =
                                if (hasSlides) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    disabledIconTint
                                },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }

    if (showIntervalSheet) {
        ModalBottomSheet(
            onDismissRequest = { showIntervalSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                SwitchEveryPicker(
                    intervalSec = uiState.switchIntervalSec,
                    isCustomSelected = uiState.isCustomIntervalSelected,
                    onSelectPreset = onSelectPresetInterval,
                    onSelectCustomMode = onSelectCustomIntervalMode,
                    onCustomHmsChange = onCustomHmsChange,
                )
            }
        }
    }

    val fullscreenIdx = uiState.fullscreenInitialIndex
    if (fullscreenIdx != null && uiState.slides.isNotEmpty()) {
        FullscreenSlideshowViewer(
            slides = uiState.slides,
            thumbnails = thumbnails,
            initialIndex = fullscreenIdx,
            orientation = uiState.orientation,
            onRenderSlide = onRenderFullscreenSlide,
            onDismiss = onCloseFullscreen,
            onEditSlide = { slide ->
                onCloseFullscreen()
                onEditSlide(slide)
            },
        )
    }
}

@Composable
private fun QueueHeader(
    activeCount: Int,
    totalCount: Int,
    maxActiveSlots: Int,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Queue",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    val label =
                        if (totalCount > maxActiveSlots) {
                            "$activeCount of $totalCount active"
                        } else {
                            "$activeCount / $maxActiveSlots active"
                        }
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 6-segment active bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(maxActiveSlots) { index ->
                val filled = index < activeCount
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (filled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Press and hold any photo to reorder.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QueueSlideCard(
    slide: SlideItem,
    slotNumber: Int,
    isActive: Boolean,
    orientation: ProjectOrientation,
    thumbnail: Bitmap?,
    isDragging: Boolean,
    dragOffsetX: Float,
    dragOffsetY: Float,
    onBoundsChanged: (Rect) -> Unit,
    onTap: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val scale by animateFloatAsState(if (isDragging) 1.05f else 1f, label = "card_scale")
    val elevation by animateDpAsState(if (isDragging) 12.dp else 2.dp, label = "card_elevation")
    val borderColor =
        when {
            isDragging -> MaterialTheme.colorScheme.primary
            isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.outline
        }
    val badgeNumber = slotNumber.toString().padStart(2, '0')

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .zIndex(if (isDragging) 10f else 0f)
                .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
                .graphicsLayer {
                    translationX = dragOffsetX
                    translationY = dragOffsetY
                    scaleX = scale
                    scaleY = scale
                }.pointerInput(slide.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { onDragStart() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.x, dragAmount.y)
                        },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragEnd() },
                    )
                },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = elevation,
        border = BorderStroke(if (isDragging || isActive) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            val slideOrientation = slide.effectiveOrientation(orientation)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(ProjectOrientation.PORTRAIT.aspectRatio())
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .clickable(onClick = onTap),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        if (slideOrientation.isLandscape) {
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                                .aspectRatio(slideOrientation.aspectRatio())
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFBEC4C6))
                        } else {
                            Modifier
                                .fillMaxSize()
                                .background(Color(0xFFBEC4C6))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = slide.label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = slide.label,
                            fontSize = 12.sp,
                            color = Color(0xFF2E2931),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                // Slot badge (01..06 amber, 07+ muted)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color =
                        if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Black.copy(alpha = 0.65f)
                        },
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                ) {
                    Text(
                        text = badgeNumber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) MaterialTheme.colorScheme.onPrimary else Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                // Remove button (×)
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(24.dp)
                            .clickable(onClick = onDelete),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove ${slide.label}",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clickable(onClick = onDuplicate),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Duplicate ${slide.label}",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clickable(onClick = onEdit),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit ${slide.label}",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StandbyDivider(
    standbyCount: Int,
    maxActiveSlots: Int,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Standby · Drag into top $maxActiveSlots to upload",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$standbyCount waiting",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyQueueCard(onAddPhotos: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.AddPhotoAlternate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Your slideshow queue is empty",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Add photos from Studio or pick several at once. Top 6 upload; extras wait in Standby.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onAddPhotos,
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Add Photos")
            }
        }
    }
}
