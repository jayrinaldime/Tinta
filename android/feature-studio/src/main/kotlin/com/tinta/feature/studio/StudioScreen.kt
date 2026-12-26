package com.tinta.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Main Tinta Studio screen housing the tactile `552:768` / `768:552` bezel canvas, Focused
 * Image/Background/Overlay Editing modes, and the docked [StudioBottomToolbar].
 */
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    previewBitmap: Bitmap?,
    onAction: (StudioAction) -> Unit,
    modifier: Modifier = Modifier,
    isInSlideshow: Boolean = false,
    backgroundOnlyBitmap: Bitmap? = null,
    textOverlayBitmap: Bitmap? = null,
    overlayBitmaps: Map<String, Bitmap> = emptyMap(),
) {
    val slide = uiState.slide
    val hasSlide = slide != null
    val selectedLayer = uiState.selectedTextLayer
    val selectedImageLayer = uiState.selectedImageLayer
    val selectedShapeLayer = uiState.selectedShapeLayer
    val isEditingText = selectedLayer != null
    val isEditingImageOverlay = !isEditingText && selectedImageLayer != null
    val isEditingShape = !isEditingText && !isEditingImageOverlay && selectedShapeLayer != null
    val isEditingBackground =
        !isEditingText && !isEditingImageOverlay && !isEditingShape && uiState.isEditingBackground && slide != null
    val isFocusedMode = isEditingText || isEditingImageOverlay || isEditingShape || isEditingBackground
    var activeTextPopup by remember(selectedLayer?.id) { mutableStateOf<TextOptionPopup?>(null) }
    var showAddShapeDialog by remember { mutableStateOf(false) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Tactile physical E-Ink bezel canvas (with floating Tune / Font / Style pop-up above dock)
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        ) {
            EInkBezelCanvas(
                previewBitmap = previewBitmap,
                backgroundOnlyBitmap = backgroundOnlyBitmap,
                textOverlayBitmap = textOverlayBitmap,
                overlayBitmaps = overlayBitmaps,
                hasSlide = hasSlide,
                usesPhotoBackground = slide?.usesPhotoBackground ?: true,
                orientation = uiState.orientation,
                textLayers = slide?.textLayers.orEmpty(),
                imageLayers = slide?.imageLayers.orEmpty(),
                shapeLayers = slide?.shapeLayers.orEmpty(),
                selectedTextLayerId = uiState.selectedTextLayerId,
                selectedImageLayerId = uiState.selectedImageLayerId,
                selectedShapeLayerId = uiState.selectedShapeLayerId,
                onPickPhoto = { onAction(StudioAction.PickPhoto) },
                onStartSolid = { onAction(StudioAction.StartSolid) },
                onStartGradient = { onAction(StudioAction.StartGradient) },
                onCanvasTap = {
                    if (hasSlide) {
                        if (isEditingBackground) {
                            onAction(StudioAction.ExitBackgroundMode)
                        } else {
                            onAction(StudioAction.EnterBackgroundMode)
                        }
                    }
                },
                onTransformDelta = { scale, dx, dy ->
                    onAction(StudioAction.TransformDelta(scale, dx, dy))
                },
                onDoubleTapReset = { onAction(StudioAction.ResetTransform) },
                onSelectTextLayer = { onAction(StudioAction.SelectTextLayer(it)) },
                onMoveTextLayer = { id, dx, dy -> onAction(StudioAction.MoveTextLayer(id, dx, dy)) },
                onScaleTextLayer = { id, factor -> onAction(StudioAction.ScaleTextLayer(id, factor)) },
                onRotateTextLayer = { id, deg -> onAction(StudioAction.RotateTextLayer(id, deg)) },
                onSelectImageLayer = { onAction(StudioAction.SelectImageLayer(it)) },
                onMoveImageLayer = { id, dx, dy -> onAction(StudioAction.MoveImageLayer(id, dx, dy)) },
                onScaleImageLayer = { id, factor -> onAction(StudioAction.ScaleImageLayer(id, factor)) },
                onRotateImageLayer = { id, deg -> onAction(StudioAction.RotateImageLayer(id, deg)) },
                onSelectShapeLayer = { onAction(StudioAction.SelectShapeLayer(it)) },
                onMoveShapeLayer = { id, dx, dy -> onAction(StudioAction.MoveShapeLayer(id, dx, dy)) },
                onScaleShapeLayer = { id, factor -> onAction(StudioAction.ScaleShapeLayer(id, factor)) },
                onRotateShapeLayer = { id, deg -> onAction(StudioAction.RotateShapeLayer(id, deg)) },
                modifier = Modifier.fillMaxSize(),
            )

            // Floating Tune pop-up anchored above the bottom dock — never shrinks the canvas
            androidx.compose.animation.AnimatedVisibility(
                visible = isEditingBackground && uiState.isTuneExpanded,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp),
            ) {
                if (slide != null) {
                    BackgroundTunePopupCard(
                        brightness = slide.adjustments.brightness,
                        contrast = slide.adjustments.contrast,
                        saturation = slide.adjustments.saturation,
                        onBrightnessChange = { onAction(StudioAction.BrightnessChange(it)) },
                        onContrastChange = { onAction(StudioAction.ContrastChange(it)) },
                        onSaturationChange = { onAction(StudioAction.SaturationChange(it)) },
                        onResetTune = { onAction(StudioAction.ResetTune) },
                        onClose = { onAction(StudioAction.ToggleTuneExpanded) },
                    )
                }
            }
            // Floating Font / Style picker pop-up anchored above the compact Text dock
            androidx.compose.animation.AnimatedVisibility(
                visible = isEditingText && activeTextPopup != null,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp),
            ) {
                val popup = activeTextPopup
                if (selectedLayer != null && popup != null) {
                    TextOptionPopupCard(
                        popup = popup,
                        selectedFont = selectedLayer.font,
                        selectedStyle = selectedLayer.style,
                        onSelectFont = { font ->
                            onAction(StudioAction.FontChange(selectedLayer.id, font))
                            activeTextPopup = null
                        },
                        onSelectStyle = { style ->
                            onAction(StudioAction.StyleChange(selectedLayer.id, style))
                            activeTextPopup = null
                        },
                        onClose = { activeTextPopup = null },
                    )
                }
            }
        }

        if (isFocusedMode) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                when {
                    isEditingText -> {
                        TextOverlayControls(
                            layer = selectedLayer,
                            activePopup = activeTextPopup,
                            onTogglePopup = { target ->
                                activeTextPopup = if (activeTextPopup == target) null else target
                            },
                            onTextChange = { onAction(StudioAction.TextChange(selectedLayer.id, it)) },
                            onColorChange = { onAction(StudioAction.ColorChange(selectedLayer.id, it)) },
                            onPillColorChange = { onAction(StudioAction.PillColorChange(selectedLayer.id, it)) },
                            onOutlineColorChange = { onAction(StudioAction.OutlineColorChange(selectedLayer.id, it)) },
                            onBringForward = { onAction(StudioAction.BringOverlayForward(selectedLayer.id)) },
                            onSendBackward = { onAction(StudioAction.SendOverlayBackward(selectedLayer.id)) },
                            onDone = { onAction(StudioAction.DoneEditingText) },
                            onDelete = { onAction(StudioAction.DeleteTextLayer(selectedLayer.id)) },
                        )
                    }

                    isEditingImageOverlay -> {
                        ImageOverlayControls(
                            layer = selectedImageLayer,
                            onBringForward = { onAction(StudioAction.BringOverlayForward(selectedImageLayer.id)) },
                            onSendBackward = { onAction(StudioAction.SendOverlayBackward(selectedImageLayer.id)) },
                            onReset = { onAction(StudioAction.ResetImageLayer(selectedImageLayer.id)) },
                            onDone = { onAction(StudioAction.DoneEditingText) },
                            onDelete = { onAction(StudioAction.DeleteImageLayer(selectedImageLayer.id)) },
                        )
                    }

                    isEditingShape -> {
                        ShapeOverlayControls(
                            layer = selectedShapeLayer,
                            onFillColorChange = {
                                onAction(StudioAction.ShapeFillColorChange(selectedShapeLayer.id, it))
                            },
                            onStrokeColorChange = {
                                onAction(StudioAction.ShapeStrokeColorChange(selectedShapeLayer.id, it))
                            },
                            onStrokeWidthChange = {
                                onAction(StudioAction.ShapeStrokeWidthChange(selectedShapeLayer.id, it))
                            },
                            onBringForward = { onAction(StudioAction.BringOverlayForward(selectedShapeLayer.id)) },
                            onSendBackward = { onAction(StudioAction.SendOverlayBackward(selectedShapeLayer.id)) },
                            onDone = { onAction(StudioAction.DoneEditingText) },
                            onDelete = { onAction(StudioAction.DeleteShapeLayer(selectedShapeLayer.id)) },
                        )
                    }

                    isEditingBackground -> {
                        ImageBackgroundControls(
                            slide = slide,
                            isTuneExpanded = uiState.isTuneExpanded,
                            onDone = { onAction(StudioAction.ExitBackgroundMode) },
                            onPickPhoto = { onAction(StudioAction.PickPhoto) },
                            onSelectBackground = { onAction(StudioAction.SelectBackground(it)) },
                            onUpdateSolidColor = { onAction(StudioAction.UpdateSolidColor(it)) },
                            onUpdateGradientStop = { idx, hex ->
                                onAction(StudioAction.UpdateGradientStop(idx, hex))
                            },
                            onAddGradientStop = { onAction(StudioAction.AddGradientStop) },
                            onRemoveGradientStop = { onAction(StudioAction.RemoveGradientStop(it)) },
                            onSelectGradientDirection = { onAction(StudioAction.SelectGradientDirection(it)) },
                            onRotate90 = { onAction(StudioAction.Rotate90) },
                            onResetTransform = { onAction(StudioAction.ResetTransform) },
                            onSelectPreset = { onAction(StudioAction.SelectPreset(it)) },
                            onToggleTuneExpanded = { onAction(StudioAction.ToggleTuneExpanded) },
                        )
                    }
                }
            }
        } else {
            StudioBottomToolbar(
                slide = slide,
                orientation = uiState.orientation,
                showOriginal = uiState.showOriginal,
                isInSlideshow = isInSlideshow,
                onOpenShapeDialog = { showAddShapeDialog = true },
                onAction = onAction,
            )
        }
    }

    if (showAddShapeDialog) {
        AddShapeDialog(
            onDismiss = { showAddShapeDialog = false },
            onSelectShape = { shapeType ->
                showAddShapeDialog = false
                onAction(StudioAction.AddShapeLayer(shapeType))
            },
        )
    }

    if (uiState.showNewCanvasConfirmDialog) {
        AlertDialog(
            onDismissRequest = { onAction(StudioAction.DismissNewCanvasDialog) },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "Start a new canvas?",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text =
                        "Starting a new canvas will discard your current unsaved canvas " +
                            "unless you save it to the slideshow first.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = { onAction(StudioAction.AddToSlideshowAndNew) },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                ) {
                    Text("Save & New")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onAction(StudioAction.DismissNewCanvasDialog) }) {
                        Text("Cancel")
                    }
                    TextButton(onClick = { onAction(StudioAction.DiscardAndNew) }) {
                        Text(
                            text = "Discard & New",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
    }
}
