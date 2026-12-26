package com.tinta.feature.studio

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.tinta.core.eink.CanvasBackgroundRenderer
import com.tinta.core.eink.EInkDitherer
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.DitherAlgorithm
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import android.graphics.Color as AndroidColor

internal val EINK_SWATCH_HEXES =
    listOf(
        "#000000", // Black
        "#FFFFFF", // White
        "#FFFF00", // Yellow
        "#FF0000", // Red
        "#00FF00", // Green
        "#0000FF", // Blue
    )

/**
 * Color picker offering the 6 direct E-Ink pigment swatches plus a full color wheel that
 * previews the nearest physical E-Ink pigment the display will actually print.
 */
@Composable
fun ColorPickerDialog(
    initialHex: String,
    onDismiss: () -> Unit,
    onColorSelected: (String) -> Unit,
    title: String = "Text color",
    onClear: (() -> Unit)? = null,
) {
    val initialHsv =
        remember(initialHex) {
            val hsv = FloatArray(3)
            val parsed = runCatching { initialHex.toColorInt() }.getOrDefault(AndroidColor.WHITE)
            AndroidColor.colorToHSV(parsed, hsv)
            hsv
        }
    var hue by remember(initialHex) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(initialHex) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(initialHex) { mutableFloatStateOf(initialHsv[2]) }

    val pickedHex =
        remember(hue, sat, value) {
            val argb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
            "#%06X".format(argb and 0xFFFFFF)
        }
    val ditheredSwatchBitmap =
        remember(pickedHex) {
            renderDitheredColorSwatch(pickedHex, sizePx = 28)
        }
    val ditheredImageBitmap = remember(ditheredSwatchBitmap) { ditheredSwatchBitmap.asImageBitmap() }
    DisposableEffect(ditheredSwatchBitmap) {
        onDispose {
            if (!ditheredSwatchBitmap.isRecycled) ditheredSwatchBitmap.recycle()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 6 direct physical E-Ink pigment swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    EINK_SWATCH_HEXES.forEach { hex ->
                        val preview = Color(EInkPalette.mapHexToNearestPigment(hex, simulatePhysical = true))
                        val isSelected = pickedHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(preview)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color =
                                            if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            },
                                        shape = CircleShape,
                                    ).clickable {
                                        val hsv = FloatArray(3)
                                        AndroidColor.colorToHSV(hex.toColorInt(), hsv)
                                        hue = hsv[0]
                                        sat = hsv[1]
                                        value = hsv[2]
                                    },
                        )
                    }
                }

                // Full color wheel
                ColorWheel(
                    hue = hue,
                    saturation = sat,
                    onChange = { nextHue, nextSat ->
                        hue = nextHue
                        sat = nextSat
                        value = 1f
                    },
                    modifier = Modifier.size(180.dp),
                )

                // Live actual color vs dithered E-Ink preview
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Chosen → E-Ink",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = pickedHex,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(width = 36.dp, height = 24.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(pickedHex.toColorInt()))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
                        )
                        Image(
                            bitmap = ditheredImageBitmap,
                            contentDescription = "Dithered E-Ink preview",
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.None,
                            modifier =
                                Modifier
                                    .size(width = 36.dp, height = 24.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onColorSelected(pickedHex) }) {
                Text("Use color", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onClear != null) {
                    TextButton(onClick = onClear) {
                        Text("None")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@Composable
private fun ColorWheel(
    hue: Float,
    saturation: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnChange by rememberUpdatedState(onChange)

    fun updateFromOffset(
        offset: Offset,
        width: Int,
        height: Int,
    ) {
        val center = Offset(width / 2f, height / 2f)
        val radius = (minOf(width, height) / 2f).coerceAtLeast(1f)
        val dx = offset.x - center.x
        val dy = offset.y - center.y
        val dist = hypot(dx, dy).coerceAtMost(radius)
        val angle = ((atan2(dy, dx) * 180.0 / PI) + 360.0) % 360.0
        latestOnChange(angle.toFloat(), (dist / radius).coerceIn(0f, 1f))
    }

    Canvas(
        modifier =
            modifier
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        updateFromOffset(offset, size.width, size.height)
                    }
                }.pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        updateFromOffset(change.position, size.width, size.height)
                    }
                },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minOf(size.width, size.height) / 2f
        val hueColors =
            List(13) { idx ->
                Color(AndroidColor.HSVToColor(floatArrayOf(idx * 30f % 360f, 1f, 1f)))
            }
        drawCircle(
            brush = Brush.sweepGradient(colors = hueColors, center = center),
            radius = radius,
            center = center,
        )
        drawCircle(
            brush =
                Brush.radialGradient(
                    colors = listOf(Color.White, Color.Transparent),
                    center = center,
                    radius = radius,
                ),
            radius = radius,
            center = center,
        )
        // Selection indicator
        val rad = Math.toRadians(hue.toDouble())
        val indicator =
            Offset(
                x = center.x + (cos(rad) * radius * saturation).toFloat(),
                y = center.y + (sin(rad) * radius * saturation).toFloat(),
            )
        drawCircle(color = Color.Black, radius = 9.dp.toPx(), center = indicator, style = Stroke(width = 3.dp.toPx()))
        drawCircle(color = Color.White, radius = 8.dp.toPx(), center = indicator, style = Stroke(width = 1.5.dp.toPx()))
    }
}

private fun renderDitheredColorSwatch(
    hex: String,
    sizePx: Int,
): Bitmap {
    val src = CanvasBackgroundRenderer.renderSolidArgb(sizePx, sizePx, hex)
    val indices =
        EInkDitherer.quantize(
            argb = src,
            width = sizePx,
            height = sizePx,
            palette = EInkPalette.SRGB_RGB,
            algorithm = DitherAlgorithm.FLOYD_STEINBERG,
        )
    val ditheredArgb = EInkDitherer.indicesToArgb(indices, EInkPalette.CALIBRATED_RGB)
    return createBitmap(sizePx, sizePx).also { it.setPixels(ditheredArgb, 0, sizePx, 0, 0, sizePx, sizePx) }
}
