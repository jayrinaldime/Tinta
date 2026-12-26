package com.tinta.feature.slideshow

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ViewerBezelColor = Color(0xFFE8E6DF)
private const val AUTO_PLAY_PREVIEW_MS = 2_500L

/**
 * Full-screen swipeable slideshow preview overlay with physical bezel framing,
 * `← Prev` / `Next →` controls, `01 / N` counter, progress dots, **Auto-Play / Pause**,
 * and a quick **Edit** action to jump straight into Studio.
 */
@Composable
fun FullscreenSlideshowViewer(
    slides: List<SlideItem>,
    thumbnails: Map<String, Bitmap>,
    initialIndex: Int,
    orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    onRenderSlide: (suspend (SlideItem) -> Bitmap?)? = null,
    onDismiss: () -> Unit,
    onEditSlide: (SlideItem) -> Unit,
) {
    if (slides.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val safeInitial = initialIndex.coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    var isAutoPlaying by rememberSaveable { mutableStateOf(false) }
    val fullResBitmaps = remember { mutableStateMapOf<String, Bitmap>() }
    val latestOnRenderSlide by rememberUpdatedState(onRenderSlide)

    DisposableEffect(Unit) {
        onDispose { fullResBitmaps.clear() }
    }

    // Render the active slide and its immediate neighbors at full E-Ink resolution so
    // Full Screen matches Studio Canvas 1:1 while keeping swipe transitions smooth.
    LaunchedEffect(pagerState.currentPage, slides) {
        val renderer = latestOnRenderSlide ?: return@LaunchedEffect
        val activePage = pagerState.currentPage
        val targetPages =
            listOf(activePage, activePage + 1, activePage - 1)
                .distinct()
                .filter { it in slides.indices }

        // Keep memory bounded for large standby queues by retaining a window around the active page.
        if (slides.size > 8) {
            val keepIds =
                ((activePage - 2)..(activePage + 2))
                    .filter { it in slides.indices }
                    .map { slides[it].id }
                    .toSet()
            val toEvict = fullResBitmaps.keys.filter { it !in keepIds }
            toEvict.forEach { fullResBitmaps.remove(it) }
        }

        for (pageIdx in targetPages) {
            val slide = slides[pageIdx]
            if (!fullResBitmaps.containsKey(slide.id)) {
                val rendered = renderer(slide)
                if (rendered != null) {
                    fullResBitmaps[slide.id] = rendered
                }
            }
        }
    }

    // Automatically advance while Auto-Play is active; keyed on settledPage so animateScrollToPage
    // is never cancelled mid-scroll when currentPage flips at the 50% threshold.
    LaunchedEffect(isAutoPlaying, pagerState.settledPage, slides.size) {
        if (!isAutoPlaying || slides.size <= 1) return@LaunchedEffect
        delay(AUTO_PLAY_PREVIEW_MS)
        val nextPage = (pagerState.settledPage + 1) % slides.size
        pagerState.animateScrollToPage(nextPage)
    }

    val currentSlide = slides.getOrNull(pagerState.currentPage) ?: slides.first()

    Dialog(
        onDismissRequest = {
            isAutoPlaying = false
            onDismiss()
        },
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar: counter, Edit button, Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    val number = (pagerState.currentPage + 1).toString().padStart(2, '0')
                    val total = slides.size.toString().padStart(2, '0')
                    Text(
                        text = "$number / $total",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            isAutoPlaying = false
                            onEditSlide(currentSlide)
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            isAutoPlaying = false
                            onDismiss()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close full screen preview",
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Large swipeable physical E-Ink bezel
            HorizontalPager(
                state = pagerState,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                pageSpacing = 20.dp,
            ) { page ->
                val slide = slides[page]
                val slideOrientation = slide.effectiveOrientation(orientation)
                val fullResBitmap = fullResBitmaps[slide.id]
                val bitmap = fullResBitmap ?: thumbnails[slide.id]
                val bezelStart = if (slideOrientation == ProjectOrientation.LANDSCAPE_CCW) 20.dp else 12.dp
                val bezelEnd = if (slideOrientation == ProjectOrientation.LANDSCAPE_CW) 20.dp else 12.dp
                val bezelTop = 12.dp
                val bezelBottom = if (slideOrientation.isLandscape) 12.dp else 20.dp
                val screenAspect = slideOrientation.aspectRatio()

                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val availWidth = (maxWidth - bezelStart - bezelEnd).coerceAtLeast(1.dp)
                    val availHeight = (maxHeight - bezelTop - bezelBottom).coerceAtLeast(1.dp)
                    val (screenWidth, screenHeight) =
                        if (availWidth.value / availHeight.value > screenAspect) {
                            (availHeight * screenAspect) to availHeight
                        } else {
                            availWidth to (availWidth / screenAspect)
                        }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ViewerBezelColor,
                        shadowElevation = 12.dp,
                        border = BorderStroke(1.dp, Color(0xFFD0CEC6)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .padding(
                                        start = bezelStart,
                                        end = bezelEnd,
                                        top = bezelTop,
                                        bottom = bezelBottom,
                                    ).size(width = screenWidth, height = screenHeight)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFBEC4C6)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
                            if (imageBitmap != null) {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = slide.label,
                                    contentScale =
                                        if (fullResBitmap != null) {
                                            ContentScale.FillBounds
                                        } else {
                                            ContentScale.Crop
                                        },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = slide.label,
                                    color = Color(0xFF2E2931),
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Progress dots
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dotCount = slides.size.coerceAtMost(12)
                val activeDot =
                    if (slides.size <= 12) {
                        pagerState.currentPage
                    } else {
                        ((pagerState.currentPage.toFloat() / slides.lastIndex) * (dotCount - 1)).toInt()
                    }
                repeat(dotCount) { index ->
                    val isSelected = index == activeDot
                    Box(
                        modifier =
                            Modifier
                                .size(if (isSelected) 10.dp else 7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Controls row: ← | Auto-Play / Pause | →
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val prev = if (pagerState.currentPage > 0) pagerState.currentPage - 1 else slides.lastIndex
                        scope.launch { pagerState.animateScrollToPage(prev) }
                    },
                    enabled = slides.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Previous",
                        modifier = Modifier.size(20.dp),
                    )
                }

                Button(
                    onClick = { isAutoPlaying = !isAutoPlaying },
                    enabled = slides.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor =
                                if (isAutoPlaying) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            contentColor =
                                if (isAutoPlaying) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                        ),
                    modifier = Modifier.weight(1.25f),
                ) {
                    Icon(
                        imageVector = if (isAutoPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isAutoPlaying) "Pause" else "Auto-Play",
                        modifier = Modifier.size(20.dp),
                    )
                }

                OutlinedButton(
                    onClick = {
                        val next = (pagerState.currentPage + 1) % slides.size
                        scope.launch { pagerState.animateScrollToPage(next) }
                    },
                    enabled = slides.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Next",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
