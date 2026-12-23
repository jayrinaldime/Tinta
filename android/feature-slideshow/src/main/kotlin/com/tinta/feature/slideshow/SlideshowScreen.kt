package com.tinta.feature.slideshow

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
@Composable
fun SlideshowScreen(
    uiState: SlideshowUiState,
    thumbnails: Map<String, Bitmap>,
    onMoveSlide: (fromIndex: Int, toIndex: Int) -> Unit,
    onDeleteSlide: (slideId: String) -> Unit,
    onEditSlide: (SlideItem) -> Unit,
    onOpenFullscreen: (index: Int) -> Unit,
    onCloseFullscreen: () -> Unit,
    onSelectPresetInterval: (Int) -> Unit,
    onSelectCustomIntervalMode: () -> Unit,
    onCustomHmsChange: (hours: Int, minutes: Int, seconds: Int) -> Unit,
    onAddPhotos: () -> Unit,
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

    val activeSlots = uiState.activeSlides
    val standbySlots = uiState.standbySlides

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + active count pill + 6-segment bar
            item(span = { GridItemSpan(maxLineSpan) }, key = "queue_header") {
                QueueHeader(
                    activeCount = uiState.activeCount,
                    totalCount = uiState.totalCount,
                    maxActiveSlots = uiState.maxActiveSlots,
                    hasSlides = uiState.slides.isNotEmpty(),
                    onOpenFullscreen = { onOpenFullscreen(0) },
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

            // Switch Every card
            item(span = { GridItemSpan(maxLineSpan) }, key = "switch_every_picker") {
                Spacer(modifier = Modifier.height(4.dp))
                SwitchEveryPicker(
                    intervalSec = uiState.switchIntervalSec,
                    isCustomSelected = uiState.isCustomIntervalSelected,
                    onSelectPreset = onSelectPresetInterval,
                    onSelectCustomMode = onSelectCustomIntervalMode,
                    onCustomHmsChange = onCustomHmsChange,
                )
            }

            // Stop & Review & Upload actions (weighted so "Review & Upload" never truncates)
            item(span = { GridItemSpan(maxLineSpan) }, key = "queue_actions") {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onStopSlideshow,
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier =
                            Modifier
                                .weight(0.75f)
                                .height(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = onReviewAndUpload,
                        enabled = uiState.slides.isNotEmpty(),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        modifier =
                            Modifier
                                .weight(1.45f)
                                .height(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Upload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Review & Upload",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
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
    hasSlides: Boolean,
    onOpenFullscreen: () -> Unit,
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

            OutlinedButton(
                onClick = onOpenFullscreen,
                enabled = hasSlides,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("Full Screen", fontSize = 13.sp)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.OpenInFull,
                    contentDescription = "Open full screen preview",
                    modifier = Modifier.size(16.dp),
                )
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
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(orientation.aspectRatio())
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFBEC4C6))
                        .clickable(onClick = onTap),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slide.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clickable(onClick = onEdit),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit ${slide.label}",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Edit",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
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
