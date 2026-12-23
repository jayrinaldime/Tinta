package com.tinta.feature.studio

import android.graphics.Bitmap
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextLayer
import kotlin.math.roundToInt

private val BezelPaper = Color(0xFFE8E6DF)
private val BezelOuterBorder = Color(0xFFCFC8B8)
private val BezelInnerBorder = Color(0xFFC9C5BA)
private val EmptyScreenBg = Color(0xFFDDDBD2)
private val BezelShadowColor = Color(0x331C2327)

/**
 * Tactile `552:768` physical E-Ink hardware bezel with direct multi-touch photo framing
 * (pinch-to-zoom, pan, double-tap reset — no zoom slider) and interactive text/meme layers.
 */
@Composable
fun EInkBezelCanvas(
    previewBitmap: Bitmap?,
    backgroundOnlyBitmap: Bitmap? = null,
    textOverlayBitmap: Bitmap? = null,
    hasSlide: Boolean,
    usesPhotoBackground: Boolean = true,
    orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    textLayers: List<TextLayer>,
    selectedTextLayerId: String?,
    onPickPhoto: () -> Unit,
    onStartSolid: () -> Unit = {},
    onStartGradient: () -> Unit = {},
    onCanvasTap: () -> Unit = {},
    onTransformDelta: (scaleFactor: Float, panDx: Float, panDy: Float) -> Unit,
    onDoubleTapReset: () -> Unit,
    onSelectTextLayer: (String?) -> Unit,
    onMoveTextLayer: (id: String, dxNormalized: Float, dyNormalized: Float) -> Unit,
    onScaleTextLayer: (id: String, scaleFactor: Float) -> Unit,
    onRotateTextLayer: (id: String, deltaDeg: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val latestOnCanvasTap by rememberUpdatedState(onCanvasTap)
    val latestOnSelectTextLayer by rememberUpdatedState(onSelectTextLayer)
    val latestOnTransformDelta by rememberUpdatedState(onTransformDelta)
    val latestOnDoubleTapReset by rememberUpdatedState(onDoubleTapReset)
    // GPU-accelerated live gesture deltas applied directly via graphicsLayer ONLY to the photo
    // background layer while fingers are down, keeping text overlays completely stationary.
    var liveScale by remember { mutableFloatStateOf(1f) }
    var livePanX by remember { mutableFloatStateOf(0f) }
    var livePanY by remember { mutableFloatStateOf(0f) }
    var isGesturing by remember { mutableStateOf(false) }

    // Reset live preview transform as soon as the freshly rendered bitmap arrives after lift.
    LaunchedEffect(previewBitmap) {
        if (!isGesturing) {
            liveScale = 1f
            livePanX = 0f
            livePanY = 0f
        }
    }

    val logicalWidth = orientation.logicalWidth(EInkPalette.DEFAULT_WIDTH, EInkPalette.DEFAULT_HEIGHT)
    val logicalHeight = orientation.logicalHeight(EInkPalette.DEFAULT_WIDTH, EInkPalette.DEFAULT_HEIGHT)
    val bezelStart = if (orientation == ProjectOrientation.LANDSCAPE_CCW) 20.dp else 12.dp
    val bezelEnd = if (orientation == ProjectOrientation.LANDSCAPE_CW) 20.dp else 12.dp
    val bezelBottom = if (orientation.isLandscape) 12.dp else 20.dp

    Box(
        modifier =
            modifier
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(18.dp),
                    ambientColor = BezelShadowColor,
                    spotColor = BezelShadowColor,
                ).clip(RoundedCornerShape(18.dp))
                .background(BezelPaper)
                .border(1.dp, BezelOuterBorder, RoundedCornerShape(18.dp))
                .padding(start = bezelStart, end = bezelEnd, top = 12.dp, bottom = bezelBottom),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .aspectRatio(logicalWidth.toFloat() / logicalHeight.toFloat())
                    .clip(RoundedCornerShape(4.dp))
                    .background(EmptyScreenBg)
                    .border(1.dp, BezelInnerBorder, RoundedCornerShape(4.dp))
                    .then(
                        if (hasSlide && usesPhotoBackground && selectedTextLayerId == null) {
                            Modifier
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        isGesturing = true
                                        var accZoom = 1f
                                        var accPanX = 0f
                                        var accPanY = 0f
                                        do {
                                            val event = awaitPointerEvent()
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                                accZoom = (accZoom * zoomChange).coerceIn(0.25f, 4f)
                                                accPanX += panChange.x
                                                accPanY += panChange.y
                                                liveScale = accZoom
                                                livePanX = accPanX
                                                livePanY = accPanY
                                                event.changes.forEach { it.consume() }
                                            }
                                        } while (event.changes.any { it.pressed })
                                        isGesturing = false
                                        if (accZoom != 1f || accPanX != 0f || accPanY != 0f) {
                                            latestOnTransformDelta(
                                                accZoom,
                                                accPanX / size.width.coerceAtLeast(1),
                                                accPanY / size.height.coerceAtLeast(1),
                                            )
                                        }
                                    }
                                }.pointerInput(Unit) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            liveScale = 1f
                                            livePanX = 0f
                                            livePanY = 0f
                                            latestOnDoubleTapReset()
                                        },
                                        onTap = {
                                            latestOnSelectTextLayer(null)
                                            latestOnCanvasTap()
                                        },
                                    )
                                }
                        } else if (hasSlide) {
                            Modifier.pointerInput(selectedTextLayerId, usesPhotoBackground) {
                                detectTapGestures(
                                    onTap = {
                                        if (selectedTextLayerId != null) {
                                            latestOnSelectTextLayer(null)
                                        } else {
                                            latestOnCanvasTap()
                                        }
                                    },
                                )
                            }
                        } else {
                            Modifier.clickable(onClick = onPickPhoto)
                        },
                    ),
        ) {
            val canvasWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val canvasHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            if (!hasSlide) {
                EmptyStudioPrompt(
                    onPickPhoto = onPickPhoto,
                    onStartSolid = onStartSolid,
                    onStartGradient = onStartGradient,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isGesturing && backgroundOnlyBitmap != null && textOverlayBitmap != null) {
                // Decoupled gesture mode: ONLY the photo layer transforms; text stays pinned.
                Image(
                    bitmap = backgroundOnlyBitmap.asImageBitmap(),
                    contentDescription = "E-Ink photo background",
                    contentScale = ContentScale.FillBounds,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = liveScale
                                scaleY = liveScale
                                translationX = livePanX
                                translationY = livePanY
                            },
                )
                Image(
                    bitmap = textOverlayBitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "E-Ink preview",
                    contentScale = ContentScale.FillBounds,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .then(
                                if (usesPhotoBackground && isGesturing) {
                                    Modifier.graphicsLayer {
                                        scaleX = liveScale
                                        scaleY = liveScale
                                        translationX = livePanX
                                        translationY = livePanY
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                )
            }

            // Interactive text layer selection overlays & drag/pinch/rotate handles
            if (hasSlide) {
                textLayers.forEach { layer ->
                    val isSelected = layer.id == selectedTextLayerId
                    if (isSelected) {
                        SelectedTextOverlayHandle(
                            layer = layer,
                            canvasWidthPx = canvasWidthPx,
                            canvasHeightPx = canvasHeightPx,
                            onMove = { dx, dy -> onMoveTextLayer(layer.id, dx, dy) },
                            onScale = { factor -> onScaleTextLayer(layer.id, factor) },
                            onRotateDelta = { deg -> onRotateTextLayer(layer.id, deg) },
                        )
                    } else {
                        UnselectedTextHitTarget(
                            layer = layer,
                            canvasWidthPx = canvasWidthPx,
                            canvasHeightPx = canvasHeightPx,
                            onSelect = { onSelectTextLayer(layer.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStudioPrompt(
    onPickPhoto: () -> Unit,
    onStartSolid: () -> Unit,
    onStartGradient: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.AddPhotoAlternate,
            contentDescription = null,
            tint = Color(0xFF4B5563),
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Tap to pick a photo",
            color = Color(0xFF2E2931),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Or start a signboard:",
            color = Color(0xFF5A5650),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onStartSolid,
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF5F2EA),
                modifier = Modifier.border(1.dp, BezelInnerBorder, RoundedCornerShape(10.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = Color(0xFF2E2931),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Solid",
                        color = Color(0xFF2E2931),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Surface(
                onClick = onStartGradient,
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF5F2EA),
                modifier = Modifier.border(1.dp, BezelInnerBorder, RoundedCornerShape(10.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Gradient,
                        contentDescription = null,
                        tint = Color(0xFF2E2931),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Gradient",
                        color = Color(0xFF2E2931),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun UnselectedTextHitTarget(
    layer: TextLayer,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val (boxWpx, boxHpx) =
        remember(layer.text, layer.font, layer.sizeSp, layer.style, canvasWidthPx) {
            measureTextLayerBoundsPx(context, layer, canvasWidthPx)
        }
    val padXpx = with(density) { 10.dp.toPx() }
    val padYpx = with(density) { 6.dp.toPx() }
    val totalWpx = boxWpx + padXpx * 2f
    val totalHpx = boxHpx + padYpx * 2f

    Box(
        modifier =
            Modifier
                .offset {
                    IntOffset(
                        x = (layer.x * canvasWidthPx - totalWpx / 2f).roundToInt(),
                        y = (layer.y * canvasHeightPx - totalHpx / 2f).roundToInt(),
                    )
                }.size(
                    width = with(density) { totalWpx.toDp() },
                    height = with(density) { totalHpx.toDp() },
                ).rotate(layer.rotationDeg)
                .clickable(onClick = onSelect),
    )
}

@Composable
private fun SelectedTextOverlayHandle(
    layer: TextLayer,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    onMove: (dxNormalized: Float, dyNormalized: Float) -> Unit,
    onScale: (scaleFactor: Float) -> Unit,
    onRotateDelta: (deltaDeg: Float) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val (boxWpx, boxHpx) =
        remember(layer.text, layer.font, layer.sizeSp, layer.style, canvasWidthPx) {
            measureTextLayerBoundsPx(context, layer, canvasWidthPx)
        }
    val padXpx = with(density) { 10.dp.toPx() }
    val padYpx = with(density) { 6.dp.toPx() }
    val totalWpx = boxWpx + padXpx * 2f
    val totalHpx = boxHpx + padYpx * 2f

    Box(
        modifier =
            Modifier
                .offset {
                    IntOffset(
                        x = (layer.x * canvasWidthPx - totalWpx / 2f).roundToInt(),
                        y = (layer.y * canvasHeightPx - totalHpx / 2f).roundToInt(),
                    )
                }.size(
                    width = with(density) { totalWpx.toDp() },
                    height = with(density) { totalHpx.toDp() },
                ).rotate(layer.rotationDeg)
                .pointerInput(layer.id) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pan.x != 0f || pan.y != 0f) {
                            onMove(pan.x / canvasWidthPx, pan.y / canvasHeightPx)
                        }
                        if (zoom != 1f) {
                            onScale(zoom)
                        }
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    .background(
                        if (layer.style == TextBoxStyle.PILL) {
                            Color.Black.copy(alpha = 0.16f)
                        } else {
                            Color.Transparent
                        },
                        RoundedCornerShape(8.dp),
                    ),
        )

        // Top-right rotate handle (drag left/right to rotate freely; snaps near 0°)
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 12.dp, y = (-12).dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .pointerInput(layer.id) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onRotateDelta(dragAmount.x * 0.65f)
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                contentDescription = "Rotate text",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Measures the exact visual width and height (in canvas px) of [layer] using the exact same
 * `StaticLayout` parameters as `EInkPreviewRenderer.drawTextLayer`, so the orange selection
 * outline matches the rendered text 1:1.
 */
private fun measureTextLayerBoundsPx(
    context: android.content.Context,
    layer: TextLayer,
    canvasWidthPx: Float,
): Pair<Float, Float> {
    val text = layer.text.ifEmpty { "TEXT" }
    val scaleFactor = canvasWidthPx / EInkPalette.DEFAULT_WIDTH.toFloat()
    val textSizePx = layer.sizeSp * 2.1f * scaleFactor
    val maxTextWidth = (canvasWidthPx * 0.9f).toInt().coerceAtLeast(32)
    val typeface = EInkFonts.androidTypeface(context, layer.font)

    val textPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSizePx
        }
    val layout =
        StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()

    val maxLineWidth = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f
    val extraPadX =
        when (layer.style) {
            TextBoxStyle.PILL -> textSizePx * 0.7f
            TextBoxStyle.OUTLINE -> textSizePx * 0.16f
            TextBoxStyle.PLAIN -> 0f
        }
    val extraPadY =
        when (layer.style) {
            TextBoxStyle.PILL -> textSizePx * 0.4f
            TextBoxStyle.OUTLINE -> textSizePx * 0.12f
            TextBoxStyle.PLAIN -> 0f
        }
    return (maxLineWidth + extraPadX).coerceAtLeast(24f) to (layout.height + extraPadY).coerceAtLeast(24f)
}
