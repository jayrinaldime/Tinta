package com.tinta.feature.studio

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.MAX_GRADIENT_STOPS
import com.tinta.core.model.MIN_GRADIENT_STOPS
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.SlideItem

/**
 * Focused Image / Background Properties panel shown when the user taps the canvas background.
 *
 * Houses the **Photo / Solid / Gradient** switcher, photo framing actions (Rotate 90°, Reset),
 * Solid color swatches + wheel, 2–4 stop Gradient editor + direction chips, processing presets,
 * collapsible Tune sliders, and a primary **Done** button.
 */
@Composable
fun ImageBackgroundControls(
    slide: SlideItem,
    isTuneExpanded: Boolean,
    onDone: () -> Unit,
    onPickPhoto: () -> Unit,
    onSelectBackground: (CanvasBackground) -> Unit,
    onUpdateSolidColor: (String) -> Unit,
    onUpdateGradientStop: (index: Int, hex: String) -> Unit,
    onAddGradientStop: () -> Unit,
    onRemoveGradientStop: (index: Int) -> Unit,
    onSelectGradientDirection: (GradientDirection) -> Unit,
    onRotate90: () -> Unit,
    onResetTransform: () -> Unit,
    onSelectPreset: (ProcessingPreset) -> Unit,
    onToggleTuneExpanded: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBg = slide.effectiveBackground
    var showSolidPicker by remember { mutableStateOf(false) }
    var editingGradientStopIndex by remember { mutableStateOf<Int?>(null) }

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
        // Header row: title + Done button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Background",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(10.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Done",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Background mode switcher: Photo / Solid / Gradient (horizontally scrollable, single line)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = activeBg is CanvasBackground.Photo,
                onClick = { onSelectBackground(CanvasBackground.Photo) },
                label = { Text("Photo", fontSize = 12.sp, maxLines = 1, softWrap = false) },
            )
            FilterChip(
                selected = activeBg is CanvasBackground.Solid,
                onClick = {
                    val currentHex = (activeBg as? CanvasBackground.Solid)?.colorHex ?: "#FFFFFF"
                    onSelectBackground(CanvasBackground.Solid(currentHex))
                },
                label = { Text("Solid", fontSize = 12.sp, maxLines = 1, softWrap = false) },
            )
            FilterChip(
                selected = activeBg is CanvasBackground.Gradient,
                onClick = {
                    val currentGrad =
                        (activeBg as? CanvasBackground.Gradient) ?: CanvasBackground.Gradient()
                    onSelectBackground(currentGrad)
                },
                label = { Text("Gradient", fontSize = 12.sp, maxLines = 1, softWrap = false) },
            )
        }

        // Contextual controls per background type
        when (activeBg) {
            CanvasBackground.Photo -> {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickPhoto,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Photo", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onRotate90,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Rotate90DegreesCw,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Rotate", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onResetTransform,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            is CanvasBackground.Solid -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EINK_SWATCH_HEXES.forEach { hex ->
                        val preview = Color(EInkPalette.mapHexToNearestPigment(hex, simulatePhysical = true))
                        val isSelected = activeBg.colorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier =
                                Modifier
                                    .size(34.dp)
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
                                    ).clickable { onUpdateSolidColor(hex) },
                        )
                    }
                    IconButton(
                        onClick = { showSolidPicker = true },
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Custom background color",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            is CanvasBackground.Gradient -> {
                val stops = activeBg.clampedColors()
                val previewColors =
                    stops.map { hex ->
                        Color(parseHexColorArgb(hex))
                    }

                // Live gradient preview bar
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Brush.horizontalGradient(previewColors))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                )

                // Interactive stop bar (2..4 stops)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    stops.forEachIndexed { idx, hex ->
                        val color = Color(parseHexColorArgb(hex))
                        Row(
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                    .clickable { editingGradientStopIndex = idx }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                            )
                            Text(
                                text = "Stop ${idx + 1}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (stops.size > MIN_GRADIENT_STOPS) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove stop ${idx + 1}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier =
                                        Modifier
                                            .size(16.dp)
                                            .clickable { onRemoveGradientStop(idx) },
                                )
                            }
                        }
                    }

                    if (stops.size < MAX_GRADIENT_STOPS) {
                        OutlinedButton(
                            onClick = onAddGradientStop,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add gradient stop",
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Add", fontSize = 11.sp)
                        }
                    }
                }

                // Gradient direction chips
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GradientDirection.entries.forEach { direction ->
                        FilterChip(
                            selected = activeBg.direction == direction,
                            onClick = { onSelectGradientDirection(direction) },
                            label = {
                                Text(
                                    text = direction.label,
                                    fontSize = 11.sp,
                                )
                            },
                        )
                    }
                }
            }
        }

        // Preset chips: Vibrant, Atkinson, Crisp (horizontally scrollable, single line)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val activePreset = slide.adjustments.preset
            listOf(
                ProcessingPreset.PHOTO_CALIBRATED to "Vibrant",
                ProcessingPreset.ADAPTIVE_ATKINSON to "Atkinson",
                ProcessingPreset.CRISP_GRAPHIC to "Crisp",
            ).forEach { (preset, shortLabel) ->
                val selected = activePreset == preset
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPreset(preset) },
                    label = {
                        Text(
                            text = shortLabel,
                            fontSize = 12.sp,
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

        // Collapsible Tune sliders
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleTuneExpanded)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Tune",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector =
                        if (isTuneExpanded) {
                            Icons.Rounded.ExpandLess
                        } else {
                            Icons.Rounded.ExpandMore
                        },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = isTuneExpanded) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 8.dp),
                ) {
                    BackgroundTuneSliderRow(
                        label = "Brightness",
                        value = slide.adjustments.brightness,
                        range = 0.5f..1.8f,
                        onValueChange = onBrightnessChange,
                    )
                    BackgroundTuneSliderRow(
                        label = "Contrast",
                        value = slide.adjustments.contrast,
                        range = 0.5f..1.8f,
                        onValueChange = onContrastChange,
                    )
                    BackgroundTuneSliderRow(
                        label = "Saturation",
                        value = slide.adjustments.saturation,
                        range = 0f..2f,
                        onValueChange = onSaturationChange,
                    )
                }
            }
        }
    }

    if (showSolidPicker && activeBg is CanvasBackground.Solid) {
        ColorPickerDialog(
            title = "Background color",
            initialHex = activeBg.colorHex,
            onDismiss = { showSolidPicker = false },
            onColorSelected = { hex ->
                onUpdateSolidColor(hex)
                showSolidPicker = false
            },
        )
    }

    editingGradientStopIndex?.let { idx ->
        val grad = activeBg as? CanvasBackground.Gradient
        val currentHex = grad?.clampedColors()?.getOrNull(idx) ?: "#FFFFFF"
        ColorPickerDialog(
            title = "Gradient stop ${idx + 1}",
            initialHex = currentHex,
            onDismiss = { editingGradientStopIndex = null },
            onColorSelected = { hex ->
                onUpdateGradientStop(idx, hex)
                editingGradientStopIndex = null
            },
        )
    }
}

@Composable
private fun BackgroundTuneSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(width = 68.dp, height = 18.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun parseHexColorArgb(hex: String): Int =
    runCatching { android.graphics.Color.parseColor(hex) }.getOrElse { android.graphics.Color.WHITE }
