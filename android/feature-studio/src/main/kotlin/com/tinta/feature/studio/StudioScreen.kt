package com.tinta.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.TextFields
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont

/**
 * Main Tinta Studio screen housing the tactile `552:768` bezel canvas, framing toolbar,
 * preset pills, collapsible Tune Sliders, contextual Text Overlay controls, and equal
 * 50/50 `+ Slideshow` / `Review & Upload` buttons.
 */
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    previewBitmap: Bitmap?,
    onPickPhoto: () -> Unit,
    onTransformDelta: (scaleFactor: Float, panDx: Float, panDy: Float) -> Unit,
    onRotate90: () -> Unit,
    onResetTransform: () -> Unit,
    onToggleCompareOriginal: () -> Unit,
    onSelectPreset: (ProcessingPreset) -> Unit,
    onToggleTuneExpanded: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onAddTextLayer: () -> Unit,
    onSelectTextLayer: (String?) -> Unit,
    onTextChange: (id: String, text: String) -> Unit,
    onMoveTextLayer: (id: String, dx: Float, dy: Float) -> Unit,
    onScaleTextLayer: (id: String, factor: Float) -> Unit,
    onRotateTextLayer: (id: String, deltaDeg: Float) -> Unit,
    onFontChange: (id: String, font: TextFont) -> Unit,
    onStyleChange: (id: String, style: TextBoxStyle) -> Unit,
    onColorChange: (id: String, hex: String) -> Unit,
    onDeleteTextLayer: (id: String) -> Unit,
    onAddToSlideshow: () -> Unit,
    onReviewAndUpload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val slide = uiState.slide
    val hasPhoto = slide != null
    val selectedLayer = uiState.selectedTextLayer
    val isEditingText = selectedLayer != null

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = if (isEditingText) 20.dp else 112.dp,
                ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Tactile hardware bezel canvas
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            contentAlignment = Alignment.Center,
        ) {
            EInkBezelCanvas(
                previewBitmap = previewBitmap,
                hasPhoto = hasPhoto,
                textLayers = slide?.textLayers.orEmpty(),
                selectedTextLayerId = uiState.selectedTextLayerId,
                onPickPhoto = onPickPhoto,
                onTransformDelta = onTransformDelta,
                onDoubleTapReset = onResetTransform,
                onSelectTextLayer = onSelectTextLayer,
                onMoveTextLayer = onMoveTextLayer,
                onScaleTextLayer = onScaleTextLayer,
                onRotateTextLayer = onRotateTextLayer,
                modifier = Modifier.height(370.dp),
            )
        }

        // Framing toolbar: Photo, Aa, 90°, Reset, Compare
        val disabledIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPickPhoto) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Pick photo",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onAddTextLayer, enabled = hasPhoto) {
                Icon(
                    imageVector = Icons.Rounded.TextFields,
                    contentDescription = "Add text",
                    tint = if (hasPhoto) MaterialTheme.colorScheme.onSurface else disabledIconTint,
                )
            }
            IconButton(onClick = onRotate90, enabled = hasPhoto) {
                Icon(
                    imageVector = Icons.Rounded.Rotate90DegreesCw,
                    contentDescription = "Rotate 90 degrees",
                    tint = if (hasPhoto) MaterialTheme.colorScheme.onSurface else disabledIconTint,
                )
            }
            IconButton(onClick = onResetTransform, enabled = hasPhoto) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "Reset framing",
                    tint = if (hasPhoto) MaterialTheme.colorScheme.onSurface else disabledIconTint,
                )
            }
            IconButton(onClick = onToggleCompareOriginal, enabled = hasPhoto) {
                Icon(
                    imageVector = Icons.Rounded.Compare,
                    contentDescription = if (uiState.showOriginal) "Show dithered" else "Show original",
                    tint =
                        when {
                            !hasPhoto -> disabledIconTint
                            uiState.showOriginal -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }

        if (isEditingText) {
            // Dedicated lower-screen text controls (replaces presets, Tune, Slideshow & Upload)
            TextOverlayControls(
                layer = selectedLayer,
                onTextChange = { onTextChange(selectedLayer.id, it) },
                onFontChange = { onFontChange(selectedLayer.id, it) },
                onStyleChange = { onStyleChange(selectedLayer.id, it) },
                onColorChange = { onColorChange(selectedLayer.id, it) },
                onDelete = { onDeleteTextLayer(selectedLayer.id) },
            )
        } else {
            // Preset pills: Vibrant, Atkinson, Crisp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val activePreset = slide?.adjustments?.preset ?: ProcessingPreset.PHOTO_CALIBRATED
                listOf(
                    ProcessingPreset.PHOTO_CALIBRATED to "Vibrant",
                    ProcessingPreset.ADAPTIVE_ATKINSON to "Atkinson",
                    ProcessingPreset.CRISP_GRAPHIC to "Crisp",
                ).forEach { (preset, shortLabel) ->
                    val selected = activePreset == preset
                    FilterChip(
                        selected = selected,
                        enabled = hasPhoto,
                        onClick = { onSelectPreset(preset) },
                        label = {
                            Text(
                                text = shortLabel,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Collapsible Tune Sliders
            if (slide != null) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleTuneExpanded)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Tune",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector =
                                if (uiState.isTuneExpanded) {
                                    Icons.Rounded.ExpandLess
                                } else {
                                    Icons.Rounded.ExpandMore
                                },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AnimatedVisibility(visible = uiState.isTuneExpanded) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .padding(bottom = 10.dp),
                        ) {
                            TuneSliderRow(
                                label = "Brightness",
                                value = slide.adjustments.brightness,
                                range = 0.5f..1.8f,
                                onValueChange = onBrightnessChange,
                            )
                            TuneSliderRow(
                                label = "Contrast",
                                value = slide.adjustments.contrast,
                                range = 0.5f..1.8f,
                                onValueChange = onContrastChange,
                            )
                            TuneSliderRow(
                                label = "Saturation",
                                value = slide.adjustments.saturation,
                                range = 0f..2f,
                                onValueChange = onSaturationChange,
                            )
                        }
                    }
                }
            }

            // Equal 50/50 action bar: + Slideshow / Review & Upload (no Save button)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onAddToSlideshow,
                    enabled = hasPhoto,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Slideshow", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Button(
                    onClick = onReviewAndUpload,
                    enabled = hasPhoto,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                ) {
                    Text("Review & Upload", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun TuneSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(width = 72.dp, height = 20.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
    }
}
