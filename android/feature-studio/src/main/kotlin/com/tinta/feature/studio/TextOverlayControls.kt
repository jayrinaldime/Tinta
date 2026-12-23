package com.tinta.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.model.TextLayer

private enum class TextColorTarget {
    FILL,
    PILL,
    OUTLINE,
}

/**
 * Contextual Text Style bar shown only while a [TextLayer] is selected on the Studio canvas.
 *
 * Includes a clear primary **Done** button (commits without deleting), an unmistakable **Delete**
 * trash icon visually separated from Done, and independent **Pill** / **Outline** color pickers.
 */
@Composable
fun TextOverlayControls(
    layer: TextLayer,
    onTextChange: (String) -> Unit,
    onFontChange: (TextFont) -> Unit,
    onStyleChange: (TextBoxStyle) -> Unit,
    onColorChange: (String) -> Unit,
    onPillColorChange: (String) -> Unit,
    onOutlineColorChange: (String) -> Unit,
    onBringForward: () -> Unit = {},
    onSendBackward: () -> Unit = {},
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePickerTarget by remember { mutableStateOf<TextColorTarget?>(null) }
    val fillPreviewArgb = EInkPalette.mapHexToNearestPigment(layer.colorHex, simulatePhysical = true)
    val isDarkFill =
        android.graphics.Color.red(fillPreviewArgb) +
            android.graphics.Color.green(fillPreviewArgb) +
            android.graphics.Color.blue(fillPreviewArgb) < 280
    val autoContrastHex = if (isDarkFill) "#FFFFFF" else "#000000"
    val effectivePillHex = layer.pillColorHex?.takeIf { it.isNotBlank() } ?: autoContrastHex
    val effectiveOutlineHex = layer.outlineColorHex?.takeIf { it.isNotBlank() } ?: autoContrastHex

    val previewFillColor = Color(fillPreviewArgb)
    val previewPillColor = Color(EInkPalette.mapHexToNearestPigment(effectivePillHex, simulatePhysical = true))
    val previewOutlineColor = Color(EInkPalette.mapHexToNearestPigment(effectiveOutlineHex, simulatePhysical = true))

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
        // Top row: text input with Delete and Check icons on the upper right corner
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = layer.text,
                onValueChange = onTextChange,
                placeholder = { Text("Enter text or 日本語...") },
                singleLine = false,
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Delete text layer",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            IconButton(
                onClick = onDone,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done editing text",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Font selector chips (EN + JP)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextFont.entries.forEach { font ->
                val selected = layer.font == font
                FilterChip(
                    selected = selected,
                    onClick = { onFontChange(font) },
                    label = {
                        Text(
                            text = font.label,
                            fontFamily = EInkFonts.composeFontFamily(font),
                            fontSize = 12.sp,
                        )
                    },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                )
            }
        }

        // Style toggle (Outline / Pill / Plain) — horizontally scrollable, single line
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextBoxStyle.entries.forEach { style ->
                val selected = layer.style == style
                FilterChip(
                    selected = selected,
                    onClick = { onStyleChange(style) },
                    label = {
                        Text(
                            text = style.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                )
            }
        }

        // Contextual color swatches: always Text Color, plus Pill Color or Outline Color when selected
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorSwatchButton(
                label = "Text",
                color = previewFillColor,
                onClick = { activePickerTarget = TextColorTarget.FILL },
                modifier = Modifier.weight(1f),
            )
            if (layer.style == TextBoxStyle.PILL) {
                ColorSwatchButton(
                    label = "Background",
                    color = previewPillColor,
                    onClick = { activePickerTarget = TextColorTarget.PILL },
                    modifier = Modifier.weight(1f),
                )
            }
            if (layer.style == TextBoxStyle.OUTLINE) {
                ColorSwatchButton(
                    label = "Outline",
                    color = previewOutlineColor,
                    onClick = { activePickerTarget = TextColorTarget.OUTLINE },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Unified z-order controls (relative to shapes, image overlays, and other text layers)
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
                TextColorTarget.FILL -> "Text color" to layer.colorHex
                TextColorTarget.PILL -> "Background color" to effectivePillHex
                TextColorTarget.OUTLINE -> "Outline color" to effectiveOutlineHex
            }
        ColorPickerDialog(
            title = title,
            initialHex = initialHex,
            onDismiss = { activePickerTarget = null },
            onColorSelected = { hex ->
                when (target) {
                    TextColorTarget.FILL -> onColorChange(hex)
                    TextColorTarget.PILL -> onPillColorChange(hex)
                    TextColorTarget.OUTLINE -> onOutlineColorChange(hex)
                }
                activePickerTarget = null
            },
        )
    }
}

@Composable
private fun ColorSwatchButton(
    label: String,
    color: Color,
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
                    .background(color)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)),
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
