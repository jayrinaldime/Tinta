package com.tinta.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.model.TextLayer

enum class TextOptionPopup {
    FONT,
    STYLE,
}

private enum class TextColorTarget {
    FILL,
    PILL,
    OUTLINE,
}

/**
 * Compact 2-row Text dock shown while a [TextLayer] is selected on the Studio canvas.
 *
 * Row 1: live text input + layer order (`↓` / `↑`), Delete, and Check.
 * Row 2: active Font selector pill (`Meme ▾`), active Style selector pill (`Outline ▾`),
 * Text color swatch, and Outline/Background color swatch.
 */
@Composable
fun TextOverlayControls(
    layer: TextLayer,
    activePopup: TextOptionPopup?,
    onTogglePopup: (TextOptionPopup) -> Unit,
    onTextChange: (String) -> Unit,
    onColorChange: (String) -> Unit,
    onPillColorChange: (String) -> Unit,
    onOutlineColorChange: (String) -> Unit,
    onBringForward: () -> Unit,
    onSendBackward: () -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePickerTarget by remember(layer.id) { mutableStateOf<TextColorTarget?>(null) }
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
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Row 1: Text input + layer order + Delete + Check
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            OutlinedTextField(
                value = layer.text,
                onValueChange = onTextChange,
                placeholder = { Text("Enter text or 日本語...") },
                singleLine = false,
                maxLines = 2,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onSendBackward,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Send backward",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onBringForward,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = "Bring forward",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Delete text layer",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onDone,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done editing text",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Row 2: Active Font pill, Style pill, Text color, and Outline/Background color
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OptionDropdownPill(
                label = layer.font.label,
                fontFamily = EInkFonts.composeFontFamily(layer.font),
                isOpen = activePopup == TextOptionPopup.FONT,
                onClick = { onTogglePopup(TextOptionPopup.FONT) },
            )
            OptionDropdownPill(
                label = layer.style.label,
                isOpen = activePopup == TextOptionPopup.STYLE,
                onClick = { onTogglePopup(TextOptionPopup.STYLE) },
            )
            ColorSwatchButton(
                label = "Text",
                color = previewFillColor,
                onClick = { activePickerTarget = TextColorTarget.FILL },
            )
            if (layer.style == TextBoxStyle.PILL) {
                ColorSwatchButton(
                    label = "Bg",
                    color = previewPillColor,
                    onClick = { activePickerTarget = TextColorTarget.PILL },
                )
            }
            if (layer.style == TextBoxStyle.OUTLINE) {
                ColorSwatchButton(
                    label = "Outline",
                    color = previewOutlineColor,
                    onClick = { activePickerTarget = TextColorTarget.OUTLINE },
                )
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

/**
 * Floating option picker pop-up anchored above the Text dock when choosing a [TextFont]
 * or [TextBoxStyle]. Only shown when the user taps the Font or Style selector pill.
 */
@Composable
fun TextOptionPopupCard(
    popup: TextOptionPopup,
    selectedFont: TextFont,
    selectedStyle: TextBoxStyle,
    onSelectFont: (TextFont) -> Unit,
    onSelectStyle: (TextBoxStyle) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .shadow(elevation = 12.dp, shape = RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (popup == TextOptionPopup.FONT) "Font" else "Style",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Close options",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        when (popup) {
            TextOptionPopup.FONT -> {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextFont.entries.forEach { font ->
                        val selected = font == selectedFont
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectFont(font) },
                            label = {
                                Text(
                                    text = font.label,
                                    fontFamily = EInkFonts.composeFontFamily(font),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false,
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
            }

            TextOptionPopup.STYLE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextBoxStyle.entries.forEach { style ->
                        val selected = style == selectedStyle
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectStyle(style) },
                            label = {
                                Text(
                                    text = style.label,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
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
            }
        }
    }
}

@Composable
private fun OptionDropdownPill(
    label: String,
    isOpen: Boolean,
    onClick: () -> Unit,
    fontFamily: androidx.compose.ui.text.font.FontFamily? = null,
) {
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (isOpen) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ).border(
                    width = 1.dp,
                    color = if (isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp),
                ).clickable(onClick = onClick)
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontFamily = fontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Icon(
            imageVector = Icons.Rounded.ArrowDropDown,
            contentDescription = null,
            tint = if (isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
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
                .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 18.dp, height = 18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
