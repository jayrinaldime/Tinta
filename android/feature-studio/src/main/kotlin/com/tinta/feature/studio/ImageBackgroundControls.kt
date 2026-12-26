package com.tinta.feature.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.shadow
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
    modifier: Modifier = Modifier,
) {
    val activeBg = slide.effectiveBackground
    var showSolidPicker by remember(slide.id) { mutableStateOf(false) }
    var editingGradientStopIndex by remember(slide.id) { mutableStateOf<Int?>(null) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Compact header row: title + contextual actions (Photo) or mode chips (Solid/Gradient) + check icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (activeBg is CanvasBackground.Photo) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Photo",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    CompactDockIconButton(
                        icon = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Change photo",
                        onClick = onPickPhoto,
                    )
                    CompactDockIconButton(
                        icon = Icons.Rounded.Rotate90DegreesCw,
                        contentDescription = "Rotate 90 degrees",
                        onClick = onRotate90,
                    )
                    CompactDockIconButton(
                        icon = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset photo framing",
                        onClick = onResetTransform,
                    )
                }
            } else {
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    FilterChip(
                        selected = false,
                        onClick = onPickPhoto,
                        label = { Text("Photo", fontSize = 12.sp, maxLines = 1, softWrap = false) },
                    )
                }
            }

            IconButton(
                onClick = onDone,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done editing background",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Contextual controls for Solid and Gradient backgrounds (Photo actions live in header)
        when (activeBg) {
            CanvasBackground.Photo -> Unit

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

        // Preset chips on the left + floating Tune pop-up toggle on the right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activePreset = slide.adjustments.preset
                listOf(
                    ProcessingPreset.PHOTO_CALIBRATED to "Vibrant",
                    ProcessingPreset.ADAPTIVE_ATKINSON to "Atkinson",
                    ProcessingPreset.CRISP_GRAPHIC to "Crisp",
                ).forEach { (preset, shortLabel) ->
                    val selected = activePreset == preset
                    CompactDockChip(
                        label = shortLabel,
                        selected = selected,
                        onClick = { onSelectPreset(preset) },
                    )
                }
            }

            CompactDockChip(
                label = "Tune",
                selected = isTuneExpanded,
                leadingIcon = Icons.Rounded.Tune,
                onClick = onToggleTuneExpanded,
            )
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

/**
 * Compact floating Tune pop-up anchored above the Photo/Background dock so adjusting
 * Brightness, Contrast, and Saturation never shrinks the canvas or forces scrolling.
 */
@Composable
fun BackgroundTunePopupCard(
    brightness: Float,
    contrast: Float,
    saturation: Float,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onResetTune: () -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Tune",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TextButton(
                    onClick = onResetTune,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(text = "Reset", fontSize = 12.sp)
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Close tune",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        BackgroundTuneSliderRow(
            label = "Brightness",
            value = brightness,
            range = 0.5f..1.8f,
            onValueChange = onBrightnessChange,
        )
        BackgroundTuneSliderRow(
            label = "Contrast",
            value = contrast,
            range = 0.5f..1.8f,
            onValueChange = onContrastChange,
        )
        BackgroundTuneSliderRow(
            label = "Saturation",
            value = saturation,
            range = 0f..2f,
            onValueChange = onSaturationChange,
        )
    }
}

@Composable
private fun CompactDockChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        border =
            BorderStroke(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint =
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
        }
    }
}

@Composable
private fun CompactDockIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.size(36.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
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
        modifier =
            Modifier
                .fillMaxWidth()
                .height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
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
