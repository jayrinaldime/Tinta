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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem

private val PreviewPlaceholderBg = Color(0xFFBEC4C6)
private val PreviewPlaceholderText = Color(0xFF2E2931)

@Composable
internal fun QueueSlideCard(
    slide: SlideItem,
    slotNumber: Int,
    isActive: Boolean,
    orientation: ProjectOrientation,
    thumbnail: Bitmap?,
    isDragging: Boolean,
    dragOffsetX: Float,
    dragOffsetY: Float,
    onBoundsChanged: (Rect) -> Unit,
    onBoundsDisposed: () -> Unit,
    onTap: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnBoundsDisposed by rememberUpdatedState(onBoundsDisposed)
    DisposableEffect(slide.id) {
        onDispose { latestOnBoundsDisposed() }
    }

    val scale by animateFloatAsState(if (isDragging) 1.05f else 1f, label = "card_scale")
    val elevation by animateDpAsState(if (isDragging) 12.dp else 2.dp, label = "card_elevation")
    val borderColor =
        when {
            isDragging -> MaterialTheme.colorScheme.primary
            isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.outline
        }
    val badgeNumber = slotNumber.toString().padStart(2, '0')
    val imageBitmap = remember(thumbnail) { thumbnail?.asImageBitmap() }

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
                        onDragStart = { latestOnDragStart() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            latestOnDragDelta(dragAmount.x, dragAmount.y)
                        },
                        onDragEnd = { latestOnDragEnd() },
                        onDragCancel = { latestOnDragEnd() },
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
                                .background(PreviewPlaceholderBg)
                        } else {
                            Modifier
                                .fillMaxSize()
                                .background(PreviewPlaceholderBg)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = slide.label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = slide.label,
                            fontSize = 12.sp,
                            color = PreviewPlaceholderText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                // Slot badge (01..06 active, 07+ standby)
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

                // Remove button (×) with expanded 40dp touch target around 24dp visual badge
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(40.dp)
                            .clickable(role = Role.Button, onClick = onDelete),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.68f),
                        modifier =
                            Modifier
                                .padding(6.dp)
                                .size(24.dp),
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
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onDuplicate,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(40.dp),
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
                    onClick = onEdit,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(40.dp),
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
