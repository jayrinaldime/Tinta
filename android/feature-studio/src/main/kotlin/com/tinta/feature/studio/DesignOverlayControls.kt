package com.tinta.feature.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import kotlin.math.roundToInt

private enum class ShapeColorTarget {
    FILL,
    STROKE,
}

/**
 * Focused properties panel shown when a foreground [ImageLayer] overlay is selected.
 */
@Composable
fun ImageOverlayControls(
    @Suppress("UNUSED_PARAMETER") layer: ImageLayer,
    onBringForward: () -> Unit,
    onSendBackward: () -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OverlayPanelHeader(
            title = "Image Overlay",
            onDelete = onDelete,
            onDone = onDone,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onSendBackward,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Backward", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onBringForward,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Forward", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onReset,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reset", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Focused properties panel shown when a foreground [ShapeLayer] is selected.
 */
@Composable
fun ShapeOverlayControls(
    layer: ShapeLayer,
    onFillColorChange: (String?) -> Unit,
    onStrokeColorChange: (String?) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onBringForward: () -> Unit,
    onSendBackward: () -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePickerTarget by remember { mutableStateOf<ShapeColorTarget?>(null) }

    val fillColor =
        layer.fillColorHex
            ?.takeIf { it.isNotBlank() }
            ?.let { Color(EInkPalette.mapHexToNearestPigment(it, simulatePhysical = true)) }
    val strokeColor =
        layer.strokeColorHex
            ?.takeIf { it.isNotBlank() }
            ?.let { Color(EInkPalette.mapHexToNearestPigment(it, simulatePhysical = true)) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OverlayPanelHeader(
            title = layer.type.label,
            onDelete = onDelete,
            onDone = onDone,
        )

        // Color swatches: Fill (for closed shapes) + Border / Line
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!layer.type.isLineLike) {
                NullableColorSwatchButton(
                    label = "Fill",
                    color = fillColor,
                    onClick = { activePickerTarget = ShapeColorTarget.FILL },
                    modifier = Modifier.weight(1f),
                )
            }
            NullableColorSwatchButton(
                label = if (layer.type.isLineLike) "Line" else "Border",
                color = strokeColor,
                onClick = { activePickerTarget = ShapeColorTarget.STROKE },
                modifier = Modifier.weight(1f),
            )
        }

        // Border / line thickness slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Width",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(44.dp),
            )
            Slider(
                value = layer.strokeWidthDp,
                onValueChange = onStrokeWidthChange,
                valueRange = MIN_STROKE_WIDTH_DP..MAX_STROKE_WIDTH_DP,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${layer.strokeWidthDp.roundToInt()}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(24.dp),
            )
        }

        // Unified z-order controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onSendBackward,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Backward", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onBringForward,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Forward", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
    }

    activePickerTarget?.let { target ->
        val (title, initialHex) =
            when (target) {
                ShapeColorTarget.FILL -> "Fill color" to (layer.fillColorHex ?: "#FFFF00")
                ShapeColorTarget.STROKE ->
                    (if (layer.type.isLineLike) "Line color" else "Border color") to
                        (layer.strokeColorHex ?: "#000000")
            }
        ColorPickerDialog(
            title = title,
            initialHex = initialHex,
            onDismiss = { activePickerTarget = null },
            onClear = {
                when (target) {
                    ShapeColorTarget.FILL -> onFillColorChange(null)
                    ShapeColorTarget.STROKE -> onStrokeColorChange(null)
                }
                activePickerTarget = null
            },
            onColorSelected = { hex ->
                when (target) {
                    ShapeColorTarget.FILL -> onFillColorChange(hex)
                    ShapeColorTarget.STROKE -> onStrokeColorChange(hex)
                }
                activePickerTarget = null
            },
        )
    }
}

/**
 * Clean shape picker dialog showing all 6 basic [ShapeType] primitives.
 */
@Composable
fun AddShapeDialog(
    onDismiss: () -> Unit,
    onSelectShape: (ShapeType) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Add shape",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShapeType.entries.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowItems.forEach { shapeType ->
                            Surface(
                                onClick = { onSelectShape(shapeType) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ShapePreviewGlyph(
                                        type = shapeType,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Text(
                                        text = shapeType.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun OverlayPanelHeader(
    title: String,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Delete overlay",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            IconButton(
                onClick = onDone,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done editing overlay",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun NullableColorSwatchButton(
    label: String,
    color: Color?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 28.dp, height = 18.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color ?: Color.Transparent)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (color == null) {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = "None",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        Text(
            text = if (color == null) "$label: None" else label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ShapePreviewGlyph(
    type: ShapeType,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.height(30.dp)) {
        val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        val w = size.width
        val h = size.height
        val pad = 3.dp.toPx()
        when (type) {
            ShapeType.RECTANGLE -> {
                drawRect(
                    color = color,
                    topLeft = Offset(pad, pad * 1.6f),
                    size = Size(w - pad * 2f, h - pad * 3.2f),
                    style = stroke,
                )
            }

            ShapeType.ROUNDED_RECT -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(pad, pad * 1.6f),
                    size = Size(w - pad * 2f, h - pad * 3.2f),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    style = stroke,
                )
            }

            ShapeType.CIRCLE -> {
                drawCircle(
                    color = color,
                    radius = (minOf(w, h) - pad * 2f) / 2f,
                    style = stroke,
                )
            }

            ShapeType.TRIANGLE -> {
                val path =
                    Path().apply {
                        moveTo(w / 2f, pad)
                        lineTo(w - pad, h - pad)
                        lineTo(pad, h - pad)
                        close()
                    }
                drawPath(path = path, color = color, style = stroke)
            }

            ShapeType.LINE -> {
                drawLine(
                    color = color,
                    start = Offset(pad, h / 2f),
                    end = Offset(w - pad, h / 2f),
                    strokeWidth = 2.8.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            ShapeType.ARROW -> {
                drawLine(
                    color = color,
                    start = Offset(pad, h / 2f),
                    end = Offset(w - pad * 1.5f, h / 2f),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val head =
                    Path().apply {
                        moveTo(w - pad, h / 2f)
                        lineTo(w - pad * 3.6f, h / 2f - 5.dp.toPx())
                        lineTo(w - pad * 3.6f, h / 2f + 5.dp.toPx())
                        close()
                    }
                drawPath(path = head, color = color)
            }
        }
    }
}
