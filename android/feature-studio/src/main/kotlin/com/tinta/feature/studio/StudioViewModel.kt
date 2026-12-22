package com.tinta.feature.studio

import androidx.lifecycle.ViewModel
import com.tinta.core.model.CropTransform
import com.tinta.core.model.ImageAdjustments
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.model.TextLayer
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ProjectRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

const val MIN_CROP_SCALE: Float = 0.5f
const val MAX_CROP_SCALE: Float = 6f
const val MIN_TEXT_SIZE_SP: Float = 14f
const val MAX_TEXT_SIZE_SP: Float = 120f
const val ROTATION_SNAP_THRESHOLD_DEG: Float = 5f

/**
 * UI state for the Studio framing & text/meme overlay editor.
 */
data class StudioUiState(
    val activeProjectId: String? = null,
    val slide: SlideItem? = null,
    val selectedTextLayerId: String? = null,
    val showOriginal: Boolean = false,
    val isTuneExpanded: Boolean = false,
    val isRendering: Boolean = false,
) {
    val selectedTextLayer: TextLayer?
        get() = slide?.textLayers?.firstOrNull { it.id == selectedTextLayerId }
}

/**
 * State holder for the Tinta Studio editor.
 *
 * Persistence policy:
 * - Named projects (`activeProjectId != null`) auto-save only the active slide JSON on edits.
 * - Unnamed drafts (`activeProjectId == null`) persist only inside [DraftManager].
 */
class StudioViewModel(
    private val projectRepository: ProjectRepository? = null,
    private val draftManager: DraftManager? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    /**
     * Loads an existing slide (e.g. from Slideshow or Saved Projects) for non-destructive editing.
     */
    fun loadSlide(
        projectId: String?,
        slide: SlideItem,
    ) {
        _uiState.value =
            StudioUiState(
                activeProjectId = projectId,
                slide = slide,
                selectedTextLayerId = null,
                showOriginal = false,
            )
    }

    /**
     * Switches the active project context without discarding the current slide.
     */
    fun setActiveProjectId(projectId: String?) {
        _uiState.update { it.copy(activeProjectId = projectId) }
    }

    /**
     * Creates a fresh slide when the user picks a new photo from the system Photo Picker.
     */
    fun startWithNewPhoto(
        label: String,
        sourceWidth: Int,
        sourceHeight: Int,
        slideId: String = newEntityId(),
        sourceFile: String = "$slideId.jpg",
        thumbFile: String = "$slideId.thumb.png",
    ): SlideItem {
        val slide =
            SlideItem(
                id = slideId,
                label = label.ifBlank { "Artwork" },
                sourceFile = sourceFile,
                thumbFile = thumbFile,
                sourceWidth = sourceWidth.coerceAtLeast(1),
                sourceHeight = sourceHeight.coerceAtLeast(1),
                transform = CropTransform(),
                adjustments = ImageAdjustments(),
                textLayers = emptyList(),
            )
        _uiState.update {
            it.copy(
                slide = slide,
                selectedTextLayerId = null,
                showOriginal = false,
            )
        }
        persist(slide)
        return slide
    }

    fun applyTransformDelta(
        scaleFactor: Float,
        panDx: Float,
        panDy: Float,
    ) {
        val current = _uiState.value.slide ?: return
        val t = current.transform
        val nextScale = (t.scale * scaleFactor).coerceIn(MIN_CROP_SCALE, MAX_CROP_SCALE)
        val updated =
            current.copy(
                transform =
                    t.copy(
                        scale = nextScale,
                        offsetX = t.offsetX + panDx,
                        offsetY = t.offsetY + panDy,
                    ),
            )
        if (updated == current) return
        // Update state immediately without blocking the UI thread with disk writes on every drag frame.
        _uiState.update { it.copy(slide = updated) }
    }

    fun rotate90() {
        updateSlide { current ->
            val nextDeg = (current.transform.rotationDegrees + 90) % 360
            current.copy(
                transform = current.transform.copy(rotationDegrees = nextDeg),
            )
        }
    }

    fun resetTransform() {
        updateSlide { current ->
            current.copy(transform = CropTransform())
        }
    }

    fun selectPreset(preset: ProcessingPreset) {
        updateSlide { current ->
            current.copy(
                adjustments =
                    current.adjustments.copy(
                        preset = preset,
                        palette = preset.palette,
                        dither = preset.dither,
                        useAppOptimizer = preset.useAppOptimizer,
                        brightness = preset.brightness,
                        contrast = preset.contrast,
                        saturation = preset.saturation,
                    ),
            )
        }
    }

    fun updateBrightness(value: Float) {
        updateSlide { current ->
            current.copy(adjustments = current.adjustments.copy(brightness = value.coerceIn(0.5f, 1.8f)))
        }
    }

    fun updateContrast(value: Float) {
        updateSlide { current ->
            current.copy(adjustments = current.adjustments.copy(contrast = value.coerceIn(0.5f, 1.8f)))
        }
    }

    fun updateSaturation(value: Float) {
        updateSlide { current ->
            current.copy(adjustments = current.adjustments.copy(saturation = value.coerceIn(0f, 2f)))
        }
    }

    fun toggleCompareOriginal() {
        _uiState.update { it.copy(showOriginal = !it.showOriginal) }
    }

    fun toggleTuneExpanded() {
        _uiState.update { it.copy(isTuneExpanded = !it.isTuneExpanded) }
    }

    fun setRendering(rendering: Boolean) {
        _uiState.update { it.copy(isRendering = rendering) }
    }

    fun addTextLayer(initialText: String = "TEXT"): TextLayer? {
        val currentSlide = _uiState.value.slide ?: return null
        val offsetStep = (currentSlide.textLayers.size % 4) * 0.08f
        val layer =
            TextLayer(
                id = newEntityId(),
                text = initialText,
                x = 0.5f,
                y = (0.22f + offsetStep).coerceIn(0.1f, 0.85f),
                sizeSp = 40f,
                rotationDeg = 0f,
                font = TextFont.MEME,
                colorHex = "#FFFFFF",
                style = TextBoxStyle.OUTLINE,
            )
        val updated = currentSlide.copy(textLayers = currentSlide.textLayers + layer)
        _uiState.update {
            it.copy(
                slide = updated,
                selectedTextLayerId = layer.id,
            )
        }
        persist(updated)
        return layer
    }

    fun selectTextLayer(layerId: String?) {
        _uiState.update { it.copy(selectedTextLayerId = layerId) }
    }

    fun updateTextLayerText(
        layerId: String,
        text: String,
    ) {
        updateTextLayer(layerId) { it.copy(text = text) }
    }

    fun moveTextLayer(
        layerId: String,
        dxNormalized: Float,
        dyNormalized: Float,
    ) {
        updateTextLayer(layerId) {
            it.copy(
                x = (it.x + dxNormalized).coerceIn(0.05f, 0.95f),
                y = (it.y + dyNormalized).coerceIn(0.05f, 0.95f),
            )
        }
    }

    fun scaleTextLayer(
        layerId: String,
        scaleFactor: Float,
    ) {
        updateTextLayer(layerId) {
            it.copy(sizeSp = (it.sizeSp * scaleFactor).coerceIn(MIN_TEXT_SIZE_SP, MAX_TEXT_SIZE_SP))
        }
    }

    /**
     * Rotates the specified layer by [deltaDeg], with magnetic snap to `0°` within
     * [ROTATION_SNAP_THRESHOLD_DEG] degrees.
     */
    fun rotateTextLayer(
        layerId: String,
        deltaDeg: Float,
    ) {
        updateTextLayer(layerId) { layer ->
            val raw = normalizeAngle(layer.rotationDeg + deltaDeg)
            val snapped = if (abs(raw) <= ROTATION_SNAP_THRESHOLD_DEG) 0f else raw
            layer.copy(rotationDeg = snapped)
        }
    }

    fun setTextLayerFont(
        layerId: String,
        font: TextFont,
    ) {
        updateTextLayer(layerId) { it.copy(font = font) }
    }

    fun setTextLayerStyle(
        layerId: String,
        style: TextBoxStyle,
    ) {
        updateTextLayer(layerId) { it.copy(style = style) }
    }

    fun setTextLayerColorHex(
        layerId: String,
        colorHex: String,
    ) {
        updateTextLayer(layerId) { it.copy(colorHex = colorHex) }
    }

    fun deleteTextLayer(layerId: String) {
        val currentSlide = _uiState.value.slide ?: return
        val updated = currentSlide.copy(textLayers = currentSlide.textLayers.filterNot { it.id == layerId })
        _uiState.update { state ->
            state.copy(
                slide = updated,
                selectedTextLayerId =
                    if (state.selectedTextLayerId == layerId) null else state.selectedTextLayerId,
            )
        }
        persist(updated)
    }

    /**
     * Explicitly persists the current slide (used when adding to Slideshow or before uploading).
     */
    fun saveCurrentSlideNow(): SlideItem? {
        val current = _uiState.value.slide ?: return null
        persist(current)
        return current
    }

    private fun updateTextLayer(
        layerId: String,
        transform: (TextLayer) -> TextLayer,
    ) {
        updateSlide { current ->
            val index = current.textLayers.indexOfFirst { it.id == layerId }
            if (index < 0) return@updateSlide current
            val updatedLayers = current.textLayers.toMutableList()
            updatedLayers[index] = transform(updatedLayers[index])
            current.copy(textLayers = updatedLayers)
        }
    }

    private fun updateSlide(transform: (SlideItem) -> SlideItem) {
        val current = _uiState.value.slide ?: return
        val updated = transform(current)
        if (updated == current) return
        _uiState.update { it.copy(slide = updated) }
        persist(updated)
    }

    private fun persist(slide: SlideItem) {
        val projectId = _uiState.value.activeProjectId
        if (projectId != null) {
            projectRepository?.saveSlide(projectId, slide, addToSlideshowIfMissing = true)
        } else {
            draftManager?.saveDraftSlide(slide)
        }
    }

    private fun normalizeAngle(angleDeg: Float): Float {
        var normalized = angleDeg % 360f
        if (normalized > 180f) normalized -= 360f
        if (normalized < -180f) normalized += 360f
        return normalized
    }
}
