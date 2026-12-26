package com.tinta.feature.studio

import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.ShapeType
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont

/**
 * Unified sealed action hierarchy emitted by [StudioScreen], replacing dozens of individual
 * lambda parameters for cleaner call sites and improved Compose skippability.
 */
sealed interface StudioAction {
    // Canvas & photo lifecycle
    data object PickPhoto : StudioAction

    data object AddImageOverlay : StudioAction

    data class AddShapeLayer(
        val type: ShapeType,
    ) : StudioAction

    data object StartSolid : StudioAction

    data object StartGradient : StudioAction

    data object NewCanvas : StudioAction

    data object DismissNewCanvasDialog : StudioAction

    data object AddToSlideshowAndNew : StudioAction

    data object DiscardAndNew : StudioAction

    data object ToggleOrientation : StudioAction

    data object ToggleCompareOriginal : StudioAction

    data object AddToSlideshow : StudioAction

    data object ReviewAndUpload : StudioAction

    // Background & photo framing/tuning
    data object EnterBackgroundMode : StudioAction

    data object ExitBackgroundMode : StudioAction

    data class SelectBackground(
        val background: CanvasBackground,
    ) : StudioAction

    data class UpdateSolidColor(
        val hex: String,
    ) : StudioAction

    data class UpdateGradientStop(
        val index: Int,
        val hex: String,
    ) : StudioAction

    data object AddGradientStop : StudioAction

    data class RemoveGradientStop(
        val index: Int,
    ) : StudioAction

    data class SelectGradientDirection(
        val direction: GradientDirection,
    ) : StudioAction

    data class TransformDelta(
        val scaleFactor: Float,
        val panDx: Float,
        val panDy: Float,
    ) : StudioAction

    data object Rotate90 : StudioAction

    data object ResetTransform : StudioAction

    data class SelectPreset(
        val preset: ProcessingPreset,
    ) : StudioAction

    data object ToggleTuneExpanded : StudioAction

    data class BrightnessChange(
        val value: Float,
    ) : StudioAction

    data class ContrastChange(
        val value: Float,
    ) : StudioAction

    data class SaturationChange(
        val value: Float,
    ) : StudioAction

    data object ResetTune : StudioAction

    // Text overlay actions
    data object AddTextLayer : StudioAction

    data class SelectTextLayer(
        val id: String?,
    ) : StudioAction

    data object DoneEditingText : StudioAction

    data class TextChange(
        val id: String,
        val text: String,
    ) : StudioAction

    data class MoveTextLayer(
        val id: String,
        val dx: Float,
        val dy: Float,
    ) : StudioAction

    data class ScaleTextLayer(
        val id: String,
        val factor: Float,
    ) : StudioAction

    data class RotateTextLayer(
        val id: String,
        val deltaDeg: Float,
    ) : StudioAction

    data class FontChange(
        val id: String,
        val font: TextFont,
    ) : StudioAction

    data class StyleChange(
        val id: String,
        val style: TextBoxStyle,
    ) : StudioAction

    data class ColorChange(
        val id: String,
        val hex: String,
    ) : StudioAction

    data class PillColorChange(
        val id: String,
        val hex: String,
    ) : StudioAction

    data class OutlineColorChange(
        val id: String,
        val hex: String,
    ) : StudioAction

    data class DeleteTextLayer(
        val id: String,
    ) : StudioAction

    // Image overlay actions
    data class SelectImageLayer(
        val id: String?,
    ) : StudioAction

    data class MoveImageLayer(
        val id: String,
        val dx: Float,
        val dy: Float,
    ) : StudioAction

    data class ScaleImageLayer(
        val id: String,
        val factor: Float,
    ) : StudioAction

    data class RotateImageLayer(
        val id: String,
        val deltaDeg: Float,
    ) : StudioAction

    data class ResetImageLayer(
        val id: String,
    ) : StudioAction

    data class DeleteImageLayer(
        val id: String,
    ) : StudioAction

    // Shape overlay actions
    data class SelectShapeLayer(
        val id: String?,
    ) : StudioAction

    data class MoveShapeLayer(
        val id: String,
        val dx: Float,
        val dy: Float,
    ) : StudioAction

    data class ScaleShapeLayer(
        val id: String,
        val factor: Float,
    ) : StudioAction

    data class RotateShapeLayer(
        val id: String,
        val deltaDeg: Float,
    ) : StudioAction

    data class ShapeFillColorChange(
        val id: String,
        val hex: String?,
    ) : StudioAction

    data class ShapeStrokeColorChange(
        val id: String,
        val hex: String?,
    ) : StudioAction

    data class ShapeStrokeWidthChange(
        val id: String,
        val widthDp: Float,
    ) : StudioAction

    data class DeleteShapeLayer(
        val id: String,
    ) : StudioAction

    // Z-order
    data class BringOverlayForward(
        val id: String,
    ) : StudioAction

    data class SendOverlayBackward(
        val id: String,
    ) : StudioAction
}
