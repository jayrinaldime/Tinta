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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.model.TextLayer

/**
 * Contextual Text Style bar shown only while a [TextLayer] is selected on the Studio canvas.
 */
@Composable
fun TextOverlayControls(
    layer: TextLayer,
    onTextChange: (String) -> Unit,
    onFontChange: (TextFont) -> Unit,
    onStyleChange: (TextBoxStyle) -> Unit,
    onColorChange: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showColorPicker by remember { mutableStateOf(false) }
    val previewColor = Color(EInkPalette.mapHexToNearestPigment(layer.colorHex, simulatePhysical = true))

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            // Color Picker swatch button
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(previewColor)
                        .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable { showColorPicker = true },
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Delete text layer",
                    tint = MaterialTheme.colorScheme.error,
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

        // Style toggle (Outline / Pill / Plain)
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showColorPicker) {
        ColorPickerDialog(
            initialHex = layer.colorHex,
            onDismiss = { showColorPicker = false },
            onColorSelected = { hex ->
                onColorChange(hex)
                showColorPicker = false
            },
        )
    }
}
