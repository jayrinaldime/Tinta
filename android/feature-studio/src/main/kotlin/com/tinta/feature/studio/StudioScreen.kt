package com.tinta.feature.studio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.sp
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.ShapeType
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont

/**
 * Main Tinta Studio screen housing the tactile `552:768` bezel canvas, streamlined main toolbar,
 * Focused Image/Background Properties mode, Focused Text Editing mode, and equal 50/50
 * `+ Slideshow` / `Review & Upload` buttons.
 */
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    previewBitmap: Bitmap?,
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
    onFlipLandscapeDirection: () -> Unit = {},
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
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = if (isFocusedMode) 20.dp else 112.dp,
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
                modifier =
                    if (uiState.orientation.isLandscape) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier.height(if (isFocusedMode) 370.dp else 400.dp)
                    },
            )
        }

        when {
            isEditingText -> {
                TextOverlayControls(
                    layer = selectedLayer,
                    onTextChange = { onTextChange(selectedLayer.id, it) },
                    onFontChange = { onFontChange(selectedLayer.id, it) },
                    onStyleChange = { onStyleChange(selectedLayer.id, it) },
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
                    onBrightnessChange = onBrightnessChange,
                    onContrastChange = onContrastChange,
                    onSaturationChange = onSaturationChange,
                )
            }

            else -> {
                // Streamlined main Studio toolbar: New Canvas, Pick Photo, Background (Solid/Gradient), Add Text, Compare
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
                    IconButton(onClick = onNewCanvas) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
                            contentDescription = "New canvas",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onPickPhoto) {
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
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Solid or gradient background",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onAddTextLayer) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = "Add text",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onAddImageOverlay) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Add image overlay",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { showAddShapeDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Category,
                            contentDescription = "Add shape",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onToggleOrientation) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription =
                                if (uiState.orientation.isLandscape) "Switch to portrait" else "Switch to landscape",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (uiState.orientation.isLandscape) {
                        IconButton(onClick = onFlipLandscapeDirection) {
                            Icon(
                                imageVector =
                                    if (uiState.orientation == ProjectOrientation.LANDSCAPE_CW) {
                                        Icons.AutoMirrored.Rounded.RotateRight
                                    } else {
                                        Icons.AutoMirrored.Rounded.RotateLeft
                                    },
                                contentDescription = "Flip landscape direction",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    IconButton(onClick = onToggleCompareOriginal, enabled = hasSlide) {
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

                // Equal 50/50 action bar: + Slideshow / Review & Upload
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onAddToSlideshow,
                        enabled = hasSlide,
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
                        enabled = hasSlide,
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
                            "unless you add it to the slideshow first.",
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
                    Text("Add to Slideshow & New")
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
