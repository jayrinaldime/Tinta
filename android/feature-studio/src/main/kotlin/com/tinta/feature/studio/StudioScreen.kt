package com.tinta.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.ShapeType
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont

/**
 * Main Tinta Studio screen housing the tactile `552:768` / `768:552` bezel canvas, Focused
 * Image/Background/Overlay Editing modes, and the docked bottom toolbar (scrollable edit tools on
 * the left + static icon-only Save & Upload pinned on the right).
 */
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    previewBitmap: Bitmap?,
    isInSlideshow: Boolean = false,
    backgroundOnlyBitmap: Bitmap? = null,
    textOverlayBitmap: Bitmap? = null,
    overlayBitmaps: Map<String, Bitmap> = emptyMap(),
    onPickPhoto: () -> Unit,
    onAddImageOverlay: () -> Unit = {},
    onAddShapeLayer: (ShapeType) -> Unit = {},
    onStartSolid: () -> Unit = {},
    onStartGradient: () -> Unit = {},
    onNewCanvas: () -> Unit = {},
    onDismissNewCanvasDialog: () -> Unit = {},
    onAddToSlideshowAndNew: () -> Unit = {},
    onDiscardAndNew: () -> Unit = {},
    onEnterBackgroundMode: () -> Unit = {},
    onExitBackgroundMode: () -> Unit = {},
    onSelectBackground: (CanvasBackground) -> Unit = {},
    onUpdateSolidColor: (String) -> Unit = {},
    onUpdateGradientStop: (index: Int, hex: String) -> Unit = { _, _ -> },
    onAddGradientStop: () -> Unit = {},
    onRemoveGradientStop: (index: Int) -> Unit = {},
    onSelectGradientDirection: (GradientDirection) -> Unit = {},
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
    onToggleOrientation: () -> Unit = {},
    onDoneEditingText: () -> Unit = { onSelectTextLayer(null) },
    onTextChange: (id: String, text: String) -> Unit,
    onMoveTextLayer: (id: String, dx: Float, dy: Float) -> Unit,
    onScaleTextLayer: (id: String, factor: Float) -> Unit,
    onRotateTextLayer: (id: String, deltaDeg: Float) -> Unit,
    onFontChange: (id: String, font: TextFont) -> Unit,
    onStyleChange: (id: String, style: TextBoxStyle) -> Unit,
    onColorChange: (id: String, hex: String) -> Unit,
    onPillColorChange: (id: String, hex: String) -> Unit = { _, _ -> },
    onOutlineColorChange: (id: String, hex: String) -> Unit = { _, _ -> },
    onDeleteTextLayer: (id: String) -> Unit,
    onSelectImageLayer: (String?) -> Unit = {},
    onMoveImageLayer: (id: String, dx: Float, dy: Float) -> Unit = { _, _, _ -> },
    onScaleImageLayer: (id: String, factor: Float) -> Unit = { _, _ -> },
    onRotateImageLayer: (id: String, deltaDeg: Float) -> Unit = { _, _ -> },
    onResetImageLayer: (id: String) -> Unit = {},
    onDeleteImageLayer: (id: String) -> Unit = {},
    onSelectShapeLayer: (String?) -> Unit = {},
    onMoveShapeLayer: (id: String, dx: Float, dy: Float) -> Unit = { _, _, _ -> },
    onScaleShapeLayer: (id: String, factor: Float) -> Unit = { _, _ -> },
    onRotateShapeLayer: (id: String, deltaDeg: Float) -> Unit = { _, _ -> },
    onShapeFillColorChange: (id: String, hex: String?) -> Unit = { _, _ -> },
    onShapeStrokeColorChange: (id: String, hex: String?) -> Unit = { _, _ -> },
    onShapeStrokeWidthChange: (id: String, widthDp: Float) -> Unit = { _, _ -> },
    onDeleteShapeLayer: (id: String) -> Unit = {},
    onBringOverlayForward: (id: String) -> Unit = {},
    onSendOverlayBackward: (id: String) -> Unit = {},
    onAddToSlideshow: () -> Unit,
    onReviewAndUpload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddShapeDialog by remember { mutableStateOf(false) }
    val slide = uiState.slide
    val hasSlide = slide != null
    val selectedLayer = uiState.selectedTextLayer
    var activeTextPopup by remember(selectedLayer?.id) { mutableStateOf<TextOptionPopup?>(null) }
    val selectedImageLayer = uiState.selectedImageLayer
    val selectedShapeLayer = uiState.selectedShapeLayer
    val isEditingText = selectedLayer != null
    val isEditingImageOverlay = selectedImageLayer != null
    val isEditingShape = selectedShapeLayer != null
    val isEditingBackground =
        uiState.isEditingBackground && slide != null && !isEditingText && !isEditingImageOverlay && !isEditingShape
    val isFocusedMode = isEditingText || isEditingImageOverlay || isEditingShape || isEditingBackground

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Tactile hardware bezel canvas — always takes all remaining vertical space above the dock
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            EInkBezelCanvas(
                previewBitmap = previewBitmap,
                backgroundOnlyBitmap = backgroundOnlyBitmap,
                textOverlayBitmap = textOverlayBitmap,
                hasSlide = hasSlide,
                usesPhotoBackground = slide?.usesPhotoBackground ?: true,
                orientation = uiState.orientation,
                textLayers = slide?.textLayers.orEmpty(),
                selectedTextLayerId = uiState.selectedTextLayerId,
                imageLayers = slide?.imageLayers.orEmpty(),
                selectedImageLayerId = uiState.selectedImageLayerId,
                shapeLayers = slide?.shapeLayers.orEmpty(),
                selectedShapeLayerId = uiState.selectedShapeLayerId,
                overlayBitmaps = overlayBitmaps,
                onPickPhoto = onPickPhoto,
                onStartSolid = onStartSolid,
                onStartGradient = onStartGradient,
                onCanvasTap = onEnterBackgroundMode,
                onTransformDelta = onTransformDelta,
                onDoubleTapReset = onResetTransform,
                onSelectTextLayer = onSelectTextLayer,
                onMoveTextLayer = onMoveTextLayer,
                onScaleTextLayer = onScaleTextLayer,
                onRotateTextLayer = onRotateTextLayer,
                onSelectImageLayer = onSelectImageLayer,
                onMoveImageLayer = onMoveImageLayer,
                onScaleImageLayer = onScaleImageLayer,
                onRotateImageLayer = onRotateImageLayer,
                onSelectShapeLayer = onSelectShapeLayer,
                onMoveShapeLayer = onMoveShapeLayer,
                onScaleShapeLayer = onScaleShapeLayer,
                onRotateShapeLayer = onRotateShapeLayer,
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
                        onBrightnessChange = onBrightnessChange,
                        onContrastChange = onContrastChange,
                        onSaturationChange = onSaturationChange,
                        onResetTune = {
                            onBrightnessChange(1f)
                            onContrastChange(1f)
                            onSaturationChange(1f)
                        },
                        onClose = onToggleTuneExpanded,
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
                            onFontChange(selectedLayer.id, font)
                            activeTextPopup = null
                        },
                        onSelectStyle = { style ->
                            onStyleChange(selectedLayer.id, style)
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
                            onTextChange = { onTextChange(selectedLayer.id, it) },
                            onColorChange = { onColorChange(selectedLayer.id, it) },
                            onPillColorChange = { onPillColorChange(selectedLayer.id, it) },
                            onOutlineColorChange = { onOutlineColorChange(selectedLayer.id, it) },
                            onBringForward = { onBringOverlayForward(selectedLayer.id) },
                            onSendBackward = { onSendOverlayBackward(selectedLayer.id) },
                            onDone = onDoneEditingText,
                            onDelete = { onDeleteTextLayer(selectedLayer.id) },
                        )
                    }

                    isEditingImageOverlay -> {
                        ImageOverlayControls(
                            layer = selectedImageLayer,
                            onBringForward = { onBringOverlayForward(selectedImageLayer.id) },
                            onSendBackward = { onSendOverlayBackward(selectedImageLayer.id) },
                            onReset = { onResetImageLayer(selectedImageLayer.id) },
                            onDone = onDoneEditingText,
                            onDelete = { onDeleteImageLayer(selectedImageLayer.id) },
                        )
                    }

                    isEditingShape -> {
                        ShapeOverlayControls(
                            layer = selectedShapeLayer,
                            onFillColorChange = { onShapeFillColorChange(selectedShapeLayer.id, it) },
                            onStrokeColorChange = { onShapeStrokeColorChange(selectedShapeLayer.id, it) },
                            onStrokeWidthChange = { onShapeStrokeWidthChange(selectedShapeLayer.id, it) },
                            onBringForward = { onBringOverlayForward(selectedShapeLayer.id) },
                            onSendBackward = { onSendOverlayBackward(selectedShapeLayer.id) },
                            onDone = onDoneEditingText,
                            onDelete = { onDeleteShapeLayer(selectedShapeLayer.id) },
                        )
                    }

                    isEditingBackground -> {
                        ImageBackgroundControls(
                            slide = slide,
                            isTuneExpanded = uiState.isTuneExpanded,
                            onDone = onExitBackgroundMode,
                            onPickPhoto = onPickPhoto,
                            onSelectBackground = onSelectBackground,
                            onUpdateSolidColor = onUpdateSolidColor,
                            onUpdateGradientStop = onUpdateGradientStop,
                            onAddGradientStop = onAddGradientStop,
                            onRemoveGradientStop = onRemoveGradientStop,
                            onSelectGradientDirection = onSelectGradientDirection,
                            onRotate90 = onRotate90,
                            onResetTransform = onResetTransform,
                            onSelectPreset = onSelectPreset,
                            onToggleTuneExpanded = onToggleTuneExpanded,
                        )
                    }
                }
            }
        } else {
            // Option 4 single bottom toolbar: scrollable edit tools on left | pinned Save & Upload on right
            val disabledIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onPickPhoto,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "Pick photo",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (slide == null) {
                                onStartSolid()
                            } else {
                                if (slide.usesPhotoBackground) {
                                    onSelectBackground(CanvasBackground.Solid("#FFFFFF"))
                                }
                                onEnterBackgroundMode()
                            }
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Solid or gradient background",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onAddTextLayer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = "Add text",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onAddImageOverlay,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Add image overlay",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = { showAddShapeDialog = true },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Category,
                            contentDescription = "Add shape",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onToggleOrientation,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription =
                                if (uiState.orientation.isLandscape) "Switch to portrait" else "Switch to landscape",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onToggleCompareOriginal,
                        enabled = hasSlide,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compare,
                            contentDescription = if (uiState.showOriginal) "Show dithered" else "Show original",
                            tint =
                                when {
                                    !hasSlide -> disabledIconTint
                                    uiState.showOriginal -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                        )
                    }
                }

                // Vertical divider separating scrollable edit tools from static Save & Upload
                Box(
                    modifier =
                        Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(MaterialTheme.colorScheme.outline),
                )

                // Pinned icon-only New, Save (hidden when already in slideshow), & Upload buttons
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = onNewCanvas,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
                                contentDescription = "New canvas",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (!isInSlideshow) {
                        Surface(
                            onClick = onAddToSlideshow,
                            enabled = hasSlide,
                            shape = RoundedCornerShape(12.dp),
                            color =
                                if (hasSlide) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = "Save to slideshow",
                                    tint =
                                        if (hasSlide) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            disabledIconTint
                                        },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = onReviewAndUpload,
                        enabled = hasSlide,
                        shape = RoundedCornerShape(12.dp),
                        color =
                            if (hasSlide) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Upload,
                                contentDescription = "Upload to display",
                                tint =
                                    if (hasSlide) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        disabledIconTint
                                    },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddShapeDialog) {
        AddShapeDialog(
            onDismiss = { showAddShapeDialog = false },
            onSelectShape = { shapeType ->
                showAddShapeDialog = false
                onAddShapeLayer(shapeType)
            },
        )
    }

    if (uiState.showNewCanvasConfirmDialog) {
        AlertDialog(
            onDismissRequest = onDismissNewCanvasDialog,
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
                    onClick = onAddToSlideshowAndNew,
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
                    TextButton(onClick = onDismissNewCanvasDialog) {
                        Text("Cancel")
                    }
                    TextButton(onClick = onDiscardAndNew) {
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
