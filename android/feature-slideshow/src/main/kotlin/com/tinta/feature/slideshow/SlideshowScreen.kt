package com.tinta.feature.slideshow

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.SlideItem

/**
 * Main **Slideshow** queue screen:
 * - Header with active/total pill and 6-segment active bar.
 * - Unlimited 2-column `LazyVerticalGrid` highlighting slots `01`–`06` and displaying
 *   a *"Standby · Drag into top 6 to upload"* divider before slot `07+`.
 * - Press-and-hold drag-to-reorder with haptic feedback and lift animation.
 * - Docked [SlideshowBottomBar] with Switch Every sheet, New Slide, Fullscreen, Play Stored,
 *   Stop, and Upload actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    onDuplicateSlide: (slideId: String) -> Unit = {},
    onRenderFullscreenSlide: (suspend (SlideItem) -> Bitmap?)? = null,
    onNewSlide: () -> Unit = onAddPhotos,
    onPlayStoredSlideshow: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val itemBounds = remember { mutableMapOf<String, Rect>() }
    var draggingSlideId by remember { mutableStateOf<String?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var dragAnchorIndex by remember { mutableIntStateOf(-1) }
    var showIntervalSheet by rememberSaveable { mutableStateOf(false) }

    val latestSlides by rememberUpdatedState(uiState.slides)
    val latestOnMoveSlide by rememberUpdatedState(onMoveSlide)

    val activeSlots = uiState.activeSlides
    val standbySlots = uiState.standbySlides
    val hasSlides = uiState.slides.isNotEmpty()

    fun startDragFor(slideId: String) {
        val currentIdx = latestSlides.indexOfFirst { it.id == slideId }
        if (currentIdx < 0) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        draggingSlideId = slideId
        dragAnchorIndex = currentIdx
        dragOffsetX = 0f
        dragOffsetY = 0f
    }

    fun handleDragDeltaFor(
        slideId: String,
        dx: Float,
        dy: Float,
    ) {
        dragOffsetX += dx
        dragOffsetY += dy
        val currentRect = itemBounds[slideId] ?: return
        val cx = currentRect.center.x + dragOffsetX
        val cy = currentRect.center.y + dragOffsetY
        val targetId =
            itemBounds.entries
                .firstOrNull { (id, rect) ->
                    id != slideId && rect.contains(Offset(cx, cy))
                }?.key
        if (targetId != null) {
            val targetIndex = latestSlides.indexOfFirst { it.id == targetId }
            if (targetIndex >= 0 && dragAnchorIndex >= 0 && targetIndex != dragAnchorIndex) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                latestOnMoveSlide(dragAnchorIndex, targetIndex)
                dragAnchorIndex = targetIndex
                dragOffsetX = 0f
                dragOffsetY = 0f
            }
        }
    }

    fun endDrag() {
        draggingSlideId = null
        dragAnchorIndex = -1
        dragOffsetX = 0f
        dragOffsetY = 0f
    }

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
                        onBoundsDisposed = { itemBounds.remove(slide.id) },
                        onTap = { onOpenFullscreen(index) },
                        onDuplicate = { onDuplicateSlide(slide.id) },
                        onEdit = { onEditSlide(slide) },
                        onDelete = { onDeleteSlide(slide.id) },
                        onDragStart = { startDragFor(slide.id) },
                        onDragDelta = { dx, dy -> handleDragDeltaFor(slide.id, dx, dy) },
                        onDragEnd = { endDrag() },
                    )
                }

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
                            onBoundsDisposed = { itemBounds.remove(slide.id) },
                            onTap = { onOpenFullscreen(globalIndex) },
                            onDuplicate = { onDuplicateSlide(slide.id) },
                            onEdit = { onEditSlide(slide) },
                            onDelete = { onDeleteSlide(slide.id) },
                            onDragStart = { startDragFor(slide.id) },
                            onDragDelta = { dx, dy -> handleDragDeltaFor(slide.id, dx, dy) },
                            onDragEnd = { endDrag() },
                        )
                    }
                }
            }
        }

        SlideshowBottomBar(
            switchIntervalSec = uiState.switchIntervalSec,
            hasSlides = hasSlides,
            onOpenIntervalSheet = { showIntervalSheet = true },
            onNewSlide = onNewSlide,
            onOpenFullscreen = { onOpenFullscreen(0) },
            onPlayStoredSlideshow = onPlayStoredSlideshow,
            onStopSlideshow = onStopSlideshow,
            onReviewAndUpload = onReviewAndUpload,
        )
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
