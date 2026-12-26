package com.tinta.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tinta.core.eink.EInkPalette
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.CropTransform
import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ImageAdjustments
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.MAX_GRADIENT_STOPS
import com.tinta.core.model.MIN_GRADIENT_STOPS
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.model.TextLayer
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ProjectRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

const val MIN_CROP_SCALE: Float = 0.5f
const val MAX_CROP_SCALE: Float = 6f
const val MIN_TEXT_SIZE_SP: Float = 14f
const val MAX_TEXT_SIZE_SP: Float = 120f
const val MIN_OVERLAY_SCALE: Float = 0.1f
const val MAX_OVERLAY_SCALE: Float = 2.5f
const val MIN_SHAPE_SIZE_NORM: Float = 0.05f
const val MAX_SHAPE_SIZE_NORM: Float = 1.5f
const val MIN_STROKE_WIDTH_DP: Float = 1f
const val MAX_STROKE_WIDTH_DP: Float = 24f
const val ROTATION_SNAP_THRESHOLD_DEG: Float = 5f

/**
 * Outcome of invoking the **New Canvas** action in Studio.
 */
enum class NewCanvasOutcome {
    /** Canvas was already empty or auto-saved from an existing slideshow slide, and is now reset. */
    RESET_IMMEDIATELY,

    /** Canvas has unsaved non-blank work not yet in Slideshow; confirmation dialog is now shown. */
    CONFIRMATION_REQUIRED,
}

/**
 * UI state for the Studio framing & text/meme overlay editor.
 */
data class StudioUiState(
    val activeProjectId: String? = null,
    val slide: SlideItem? = null,
    val orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val selectedTextLayerId: String? = null,
    val selectedImageLayerId: String? = null,
    val selectedShapeLayerId: String? = null,
    val isEditingBackground: Boolean = false,
    val showNewCanvasConfirmDialog: Boolean = false,
    val showOriginal: Boolean = false,
    val isTuneExpanded: Boolean = false,
    val isRendering: Boolean = false,
) {
    val selectedTextLayer: TextLayer?
        get() = slide?.textLayers?.firstOrNull { it.id == selectedTextLayerId }

    val selectedImageLayer: ImageLayer?
        get() = slide?.imageLayers?.firstOrNull { it.id == selectedImageLayerId }

    val selectedShapeLayer: ShapeLayer?
        get() = slide?.shapeLayers?.firstOrNull { it.id == selectedShapeLayerId }

    val hasSelectedOverlay: Boolean
        get() = selectedTextLayer != null || selectedImageLayer != null || selectedShapeLayer != null

    /**
     * True while the user is in Focused Text, Image Overlay, Shape, or Image/Background Properties
     * mode, where upper Studio toolbar, `+ Slideshow`, `Review & Upload`, and bottom nav pill hide.
     */
    val isFocusedMode: Boolean
        get() = hasSelectedOverlay || isEditingBackground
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
    private val ioDispatcher: CoroutineDispatcher? = null,
    private val persistDebounceMs: Long = 0L,
) : ViewModel() {
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()
    private var pendingPersistJob: Job? = null

    /**
     * Loads an existing slide (e.g. from Slideshow or Saved Projects) for non-destructive editing.
     */
    fun loadSlide(
        projectId: String?,
        slide: SlideItem,
        orientation: ProjectOrientation = _uiState.value.orientation,
    ) {
        pendingPersistJob?.cancel()
        val resolvedOrientation = slide.effectiveOrientation(orientation)
        _uiState.value =
            StudioUiState(
                activeProjectId = projectId,
                slide = slide,
                orientation = resolvedOrientation,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = false,
                showNewCanvasConfirmDialog = false,
                showOriginal = false,
                isTuneExpanded = false,
            )
    }

    /**
     * Switches the active project context without discarding the current slide.
     */
    fun setActiveProjectId(
        projectId: String?,
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ) {
        _uiState.update { state ->
            val resolvedOrientation = state.slide?.effectiveOrientation(orientation) ?: orientation
            state.copy(activeProjectId = projectId, orientation = resolvedOrientation)
        }
    }

    /**
     * Sets the active slide's logical [orientation] (or the pending empty-canvas orientation when
     * no slide is loaded yet) without altering other slides in the project.
     */
    fun setOrientation(orientation: ProjectOrientation) {
        var updatedSlide: SlideItem? = null
        _uiState.update { state ->
            val nextSlide = state.slide?.copy(orientation = orientation)
            updatedSlide = nextSlide
            state.copy(
                slide = nextSlide,
                orientation = orientation,
            )
        }
        updatedSlide?.let { persist(it) }
    }

    /**
     * Toggles between Portrait (`552 × 768`) and Landscape (`768 × 552`, defaulting to CW).
     */
    fun toggleOrientation() {
        val current = _uiState.value.orientation
        val next =
            if (current.isLandscape) {
                ProjectOrientation.PORTRAIT
            } else {
                ProjectOrientation.LANDSCAPE_CW
            }
        setOrientation(next)
    }

    /**
     * Flips between `LANDSCAPE_CW` (90° CW) and `LANDSCAPE_CCW` (90° CCW) when in landscape mode.
     */
    fun flipLandscapeDirection() {
        val current = _uiState.value.orientation
        if (!current.isLandscape) return
        setOrientation(current.flippedLandscape())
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
                background = CanvasBackground.Photo,
                orientation = _uiState.value.orientation,
            )
        _uiState.update {
            it.copy(
                slide = slide,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = false,
                showNewCanvasConfirmDialog = false,
                showOriginal = false,
                isTuneExpanded = false,
            )
        }
        persist(slide)
        return slide
    }

    /**
     * Replaces the background photo of the currently loaded slide while preserving its identity,
     * label, orientation, and all foreground overlays (text, image, and shape layers).
     *
     * Falls back to [startWithNewPhoto] if no slide is currently loaded.
     */
    fun replaceBackgroundPhoto(
        sourceWidth: Int,
        sourceHeight: Int,
        sourceFile: String? = null,
        thumbFile: String? = null,
    ): SlideItem {
        val existing =
            _uiState.value.slide
                ?: return startWithNewPhoto(
                    label = "Artwork",
                    sourceWidth = sourceWidth,
                    sourceHeight = sourceHeight,
                )
        val nextAdjustments =
            if (!existing.usesPhotoBackground &&
                existing.adjustments == ImageAdjustments(preset = ProcessingPreset.CRISP_GRAPHIC)
            ) {
                ImageAdjustments()
            } else {
                existing.adjustments
            }
        val updated =
            existing.copy(
                sourceFile = sourceFile ?: existing.sourceFile.ifBlank { "${existing.id}.jpg" },
                thumbFile = thumbFile ?: existing.thumbFile.ifBlank { "${existing.id}.thumb.png" },
                sourceWidth = sourceWidth.coerceAtLeast(1),
                sourceHeight = sourceHeight.coerceAtLeast(1),
                transform = CropTransform(),
                adjustments = nextAdjustments,
                background = CanvasBackground.Photo,
            )
        _uiState.update {
            it.copy(
                slide = updated,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                showNewCanvasConfirmDialog = false,
                showOriginal = false,
            )
        }
        persist(updated)
        return updated
    }

    /**
     * Creates a fresh signboard slide using a [CanvasBackground.Solid] or [CanvasBackground.Gradient]
     * without requiring a photo file on disk.
     */
    fun startWithBackground(
        background: CanvasBackground,
        label: String = "Signboard",
        enterBackgroundEditor: Boolean = true,
        slideId: String = newEntityId(),
    ): SlideItem =
        createBackgroundSlide(
            background = background,
            label = label,
            enterBackgroundEditor = enterBackgroundEditor,
            slideId = slideId,
            shouldPersist = true,
        )

    private fun createBackgroundSlide(
        background: CanvasBackground,
        label: String = "Signboard",
        enterBackgroundEditor: Boolean = true,
        slideId: String = newEntityId(),
        shouldPersist: Boolean = true,
    ): SlideItem {
        val sanitizedBg =
            when (background) {
                is CanvasBackground.Gradient ->
                    CanvasBackground.gradient(background.colorsHex, background.direction)
                else -> background
            }
        val baseAdjustments = ImageAdjustments(preset = ProcessingPreset.CRISP_GRAPHIC)
        val resolvedAdjustments =
            if (backgroundRequiresDithering(sanitizedBg)) {
                baseAdjustments.copy(dither = DitherAlgorithm.FLOYD_STEINBERG)
            } else {
                baseAdjustments
            }
        val slide =
            SlideItem(
                id = slideId,
                label = label.ifBlank { "Signboard" },
                sourceFile = "$slideId.jpg",
                thumbFile = "$slideId.thumb.png",
                sourceWidth = EInkPalette.DEFAULT_WIDTH,
                sourceHeight = EInkPalette.DEFAULT_HEIGHT,
                transform = CropTransform(),
                adjustments = resolvedAdjustments,
                textLayers = emptyList(),
                background = sanitizedBg,
                orientation = _uiState.value.orientation,
            )
        _uiState.update {
            it.copy(
                slide = slide,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = enterBackgroundEditor,
                showNewCanvasConfirmDialog = false,
                showOriginal = false,
                isTuneExpanded = false,
            )
        }
        if (shouldPersist) {
            persist(slide)
        }
        return slide
    }

    /**
     * Enters Focused Image / Background Properties mode and deselects any active text layer.
     */
    fun enterBackgroundMode() {
        if (_uiState.value.slide == null) return
        _uiState.update {
            it.copy(
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = true,
            )
        }
    }

    /**
     * Exits Focused Image / Background Properties mode back to default Studio view.
     */
    fun exitBackgroundMode() {
        _uiState.update { it.copy(isEditingBackground = false, isTuneExpanded = false) }
    }

    /**
     * Switches the active slide's background between Photo, Solid, and Gradient.
     */
    fun setBackground(background: CanvasBackground) {
        val current = _uiState.value.slide
        if (current == null) {
            startWithBackground(background)
            return
        }
        val sanitizedBg =
            when (background) {
                is CanvasBackground.Gradient ->
                    CanvasBackground.gradient(background.colorsHex, background.direction)
                else -> background
            }
        updateSlide { current ->
            val nextAdjustments =
                if (backgroundRequiresDithering(sanitizedBg) && current.adjustments.dither == DitherAlgorithm.NONE) {
                    current.adjustments.copy(
                        dither = DitherAlgorithm.FLOYD_STEINBERG,
                    )
                } else {
                    current.adjustments
                }
            current.copy(background = sanitizedBg, adjustments = nextAdjustments)
        }
    }

    /**
     * Updates the solid background hex color (converting to [CanvasBackground.Solid] if needed).
     */
    fun updateSolidBackgroundColor(colorHex: String) {
        setBackground(CanvasBackground.Solid(colorHex))
    }

    /**
     * Updates the color of a single stop in a [CanvasBackground.Gradient].
     */
    fun updateGradientStopColor(
        index: Int,
        colorHex: String,
    ) {
        updateSlide { current ->
            val grad =
                (current.effectiveBackground as? CanvasBackground.Gradient)
                    ?: CanvasBackground.Gradient()
            val stops = grad.clampedColors().toMutableList()
            if (index !in stops.indices) return@updateSlide current
            stops[index] = colorHex
            val nextBg = CanvasBackground.gradient(stops, grad.direction)
            val nextAdjustments =
                if (backgroundRequiresDithering(nextBg) && current.adjustments.dither == DitherAlgorithm.NONE) {
                    current.adjustments.copy(dither = DitherAlgorithm.FLOYD_STEINBERG)
                } else {
                    current.adjustments
                }
            current.copy(background = nextBg, adjustments = nextAdjustments)
        }
    }

    /**
     * Appends a gradient stop up to [MAX_GRADIENT_STOPS] (4).
     */
    fun addGradientStop(colorHex: String = "#0000FF") {
        updateSlide { current ->
            val grad =
                (current.effectiveBackground as? CanvasBackground.Gradient)
                    ?: CanvasBackground.Gradient()
            val stops = grad.clampedColors()
            if (stops.size >= MAX_GRADIENT_STOPS) return@updateSlide current
            current.copy(background = CanvasBackground.gradient(stops + colorHex, grad.direction))
        }
    }

    /**
     * Removes a gradient stop if more than [MIN_GRADIENT_STOPS] (2) remain.
     */
    fun removeGradientStop(index: Int) {
        updateSlide { current ->
            val grad =
                (current.effectiveBackground as? CanvasBackground.Gradient)
                    ?: return@updateSlide current
            val stops = grad.clampedColors()
            if (stops.size <= MIN_GRADIENT_STOPS || index !in stops.indices) return@updateSlide current
            val updated = stops.toMutableList().apply { removeAt(index) }
            current.copy(background = CanvasBackground.gradient(updated, grad.direction))
        }
    }

    /**
     * Changes the linear gradient direction.
     */
    fun setGradientDirection(direction: GradientDirection) {
        updateSlide { current ->
            val grad =
                (current.effectiveBackground as? CanvasBackground.Gradient)
                    ?: CanvasBackground.Gradient()
            current.copy(background = CanvasBackground.gradient(grad.clampedColors(), direction))
        }
    }

    /**
     * Three-way safe **New Canvas** flow:
     * 1. Blank canvas → reset silently.
     * 2. Existing Slideshow slide → auto-save edits back to that slide, then detach & reset.
     * 3. Non-blank canvas not yet in Slideshow → open confirmation dialog.
     */
    fun requestNewCanvas(isCurrentSlideInSlideshow: Boolean): NewCanvasOutcome {
        val current = _uiState.value.slide
        if (current == null) {
            resetToBlankCanvas()
            return NewCanvasOutcome.RESET_IMMEDIATELY
        }
        if (isCurrentSlideInSlideshow) {
            persist(current)
            resetToBlankCanvas()
            return NewCanvasOutcome.RESET_IMMEDIATELY
        }
        _uiState.update { it.copy(showNewCanvasConfirmDialog = true) }
        return NewCanvasOutcome.CONFIRMATION_REQUIRED
    }

    /**
     * Cancels the New Canvas confirmation dialog without losing work.
     */
    fun dismissNewCanvasConfirmDialog() {
        _uiState.update { it.copy(showNewCanvasConfirmDialog = false) }
    }

    /**
     * Saves the current canvas (to be added to Slideshow by the caller) and resets to a blank canvas.
     */
    fun confirmAddToSlideshowAndNew(): SlideItem? {
        val current = _uiState.value.slide
        if (current != null) {
            persist(current)
        }
        resetToBlankCanvas()
        return current
    }

    /**
     * Discards the current unsaved canvas and resets to a blank canvas.
     */
    fun confirmDiscardAndNew() {
        resetToBlankCanvas()
    }

    /**
     * Resets the Studio editor back to an empty blank canvas while keeping the active project ID.
     */
    fun resetToBlankCanvas() {
        _uiState.update {
            it.copy(
                slide = null,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = false,
                showNewCanvasConfirmDialog = false,
                showOriginal = false,
                isTuneExpanded = false,
            )
        }
    }

    fun applyTransformDelta(
        scaleFactor: Float,
        panDx: Float,
        panDy: Float,
    ) {
        updateSlide(debounced = true) { current ->
            val t = current.transform
            val nextScale = (t.scale * scaleFactor).coerceIn(MIN_CROP_SCALE, MAX_CROP_SCALE)
            val effectiveScaleFactor = if (t.scale > 0f) nextScale / t.scale else 1f
            current.copy(
                transform =
                    t.copy(
                        scale = nextScale,
                        offsetX = t.offsetX * effectiveScaleFactor + panDx,
                        offsetY = t.offsetY * effectiveScaleFactor + panDy,
                    ),
            )
        }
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
        updateSlide(debounced = true) { current ->
            current.copy(adjustments = current.adjustments.copy(brightness = value.coerceIn(0.5f, 1.8f)))
        }
    }

    fun updateContrast(value: Float) {
        updateSlide(debounced = true) { current ->
            current.copy(adjustments = current.adjustments.copy(contrast = value.coerceIn(0.5f, 1.8f)))
        }
    }

    fun updateSaturation(value: Float) {
        updateSlide(debounced = true) { current ->
            current.copy(adjustments = current.adjustments.copy(saturation = value.coerceIn(0f, 2f)))
        }
    }

    /**
     * Resets Brightness, Contrast, and Saturation back to the active preset's defaults in a
     * single atomic update.
     */
    fun resetTune() {
        updateSlide { current ->
            val preset = current.adjustments.preset
            current.copy(
                adjustments =
                    current.adjustments.copy(
                        brightness = preset.brightness,
                        contrast = preset.contrast,
                        saturation = preset.saturation,
                    ),
            )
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

    fun addTextLayer(initialText: String = "TEXT"): TextLayer {
        val currentSlide =
            _uiState.value.slide
                ?: createBackgroundSlide(
                    background = CanvasBackground.Solid("#FFFFFF"),
                    label = "Signboard",
                    enterBackgroundEditor = false,
                    shouldPersist = false,
                )
        val offsetStep = (currentSlide.textLayers.size % 4) * 0.08f
        val bg = currentSlide.effectiveBackground
        val defaultColor =
            if (bg is CanvasBackground.Solid && bg.colorHex.equals("#FFFFFF", ignoreCase = true)) {
                "#000000"
            } else {
                "#FFFFFF"
            }
        val layer =
            TextLayer(
                id = newEntityId(),
                text = initialText,
                x = 0.5f,
                y = (0.22f + offsetStep).coerceIn(0.1f, 0.85f),
                sizeSp = 40f,
                rotationDeg = 0f,
                font = TextFont.MEME,
                colorHex = defaultColor,
                style = TextBoxStyle.OUTLINE,
                zIndex = currentSlide.nextOverlayZIndex,
            )
        val updated = currentSlide.copy(textLayers = currentSlide.textLayers + layer)
        _uiState.update {
            it.copy(
                slide = updated,
                selectedTextLayerId = layer.id,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
                isEditingBackground = false,
            )
        }
        persist(updated)
        return layer
    }

    fun selectTextLayer(layerId: String?) {
        _uiState.update {
            it.copy(
                selectedTextLayerId = layerId,
                selectedImageLayerId = if (layerId != null) null else it.selectedImageLayerId,
                selectedShapeLayerId = if (layerId != null) null else it.selectedShapeLayerId,
                isEditingBackground = if (layerId != null) false else it.isEditingBackground,
            )
        }
    }

    /**
     * Commits text/image/shape editing and deselects the active overlay without deleting it.
     */
    fun doneEditingText() {
        _uiState.update {
            it.copy(
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = null,
            )
        }
    }

    /**
     * Adds a foreground [ImageLayer] overlay (e.g. logo, QR code, sticker) on top of the canvas.
     */
    fun addImageLayer(
        assetFileName: String,
        layerId: String = newEntityId(),
    ): ImageLayer {
        val currentSlide =
            _uiState.value.slide
                ?: createBackgroundSlide(
                    background = CanvasBackground.Solid("#FFFFFF"),
                    label = "Signboard",
                    enterBackgroundEditor = false,
                    shouldPersist = false,
                )
        val layer =
            ImageLayer(
                id = layerId,
                assetFileName = assetFileName,
                x = 0.5f,
                y = 0.5f,
                scale = 0.4f,
                rotationDeg = 0f,
                zIndex = currentSlide.nextOverlayZIndex,
            )
        val updated = currentSlide.copy(imageLayers = currentSlide.imageLayers + layer)
        _uiState.update {
            it.copy(
                slide = updated,
                selectedTextLayerId = null,
                selectedImageLayerId = layer.id,
                selectedShapeLayerId = null,
                isEditingBackground = false,
            )
        }
        persist(updated)
        return layer
    }

    fun selectImageLayer(layerId: String?) {
        _uiState.update {
            it.copy(
                selectedTextLayerId = if (layerId != null) null else it.selectedTextLayerId,
                selectedImageLayerId = layerId,
                selectedShapeLayerId = if (layerId != null) null else it.selectedShapeLayerId,
                isEditingBackground = if (layerId != null) false else it.isEditingBackground,
            )
        }
    }

    fun moveImageLayer(
        layerId: String,
        dxNormalized: Float,
        dyNormalized: Float,
    ) {
        updateImageLayer(layerId, debounced = true) {
            it.copy(
                x = (it.x + dxNormalized).coerceIn(0.05f, 0.95f),
                y = (it.y + dyNormalized).coerceIn(0.05f, 0.95f),
            )
        }
    }

    fun scaleImageLayer(
        layerId: String,
        scaleFactor: Float,
    ) {
        updateImageLayer(layerId, debounced = true) {
            it.copy(scale = (it.scale * scaleFactor).coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE))
        }
    }

    fun rotateImageLayer(
        layerId: String,
        deltaDeg: Float,
    ) {
        updateImageLayer(layerId, debounced = true) { layer ->
            val raw = normalizeAngle(layer.rotationDeg + deltaDeg)
            val snapped = if (abs(raw) <= ROTATION_SNAP_THRESHOLD_DEG) 0f else raw
            layer.copy(rotationDeg = snapped)
        }
    }

    fun resetImageLayerTransform(layerId: String) {
        updateImageLayer(layerId) { it.copy(scale = 0.4f, rotationDeg = 0f) }
    }

    /**
     * Deletes [layerId] from the active slide and returns the removed `assetFileName` (if any)
     * so the caller can clean up orphaned local files.
     */
    fun deleteImageLayer(layerId: String): String? {
        val currentSlide = _uiState.value.slide ?: return null
        val removed = currentSlide.imageLayers.firstOrNull { it.id == layerId } ?: return null
        val updated = currentSlide.copy(imageLayers = currentSlide.imageLayers.filterNot { it.id == layerId })
        _uiState.update { state ->
            state.copy(
                slide = updated,
                selectedImageLayerId =
                    if (state.selectedImageLayerId == layerId) null else state.selectedImageLayerId,
            )
        }
        persist(updated)
        val projectId = _uiState.value.activeProjectId
        if (projectId != null) {
            projectRepository?.deleteOverlayAssetIfUnused(projectId, removed.assetFileName)
        }
        return removed.assetFileName
    }

    /**
     * Adds a foreground basic [ShapeLayer] on top of the canvas with sensible defaults.
     */
    fun addShapeLayer(type: ShapeType): ShapeLayer {
        val currentSlide =
            _uiState.value.slide
                ?: createBackgroundSlide(
                    background = CanvasBackground.Solid("#FFFFFF"),
                    label = "Signboard",
                    enterBackgroundEditor = false,
                    shouldPersist = false,
                )
        val defaultHeight =
            when (type) {
                ShapeType.LINE, ShapeType.ARROW -> 0.08f
                ShapeType.CIRCLE -> 0.28f
                else -> 0.24f
            }
        val defaultFill = if (type.isLineLike) null else "#FFFF00"
        val layer =
            ShapeLayer(
                id = newEntityId(),
                type = type,
                x = 0.5f,
                y = 0.5f,
                widthNorm = if (type.isLineLike) 0.5f else 0.35f,
                heightNorm = defaultHeight,
                rotationDeg = 0f,
                fillColorHex = defaultFill,
                strokeColorHex = "#000000",
                strokeWidthDp = 4f,
                zIndex = currentSlide.nextOverlayZIndex,
            )
        val updated = currentSlide.copy(shapeLayers = currentSlide.shapeLayers + layer)
        _uiState.update {
            it.copy(
                slide = updated,
                selectedTextLayerId = null,
                selectedImageLayerId = null,
                selectedShapeLayerId = layer.id,
                isEditingBackground = false,
            )
        }
        persist(updated)
        return layer
    }

    fun selectShapeLayer(layerId: String?) {
        _uiState.update {
            it.copy(
                selectedTextLayerId = if (layerId != null) null else it.selectedTextLayerId,
                selectedImageLayerId = if (layerId != null) null else it.selectedImageLayerId,
                selectedShapeLayerId = layerId,
                isEditingBackground = if (layerId != null) false else it.isEditingBackground,
            )
        }
    }

    fun moveShapeLayer(
        layerId: String,
        dxNormalized: Float,
        dyNormalized: Float,
    ) {
        updateShapeLayer(layerId, debounced = true) {
            it.copy(
                x = (it.x + dxNormalized).coerceIn(0.05f, 0.95f),
                y = (it.y + dyNormalized).coerceIn(0.05f, 0.95f),
            )
        }
    }

    fun scaleShapeLayer(
        layerId: String,
        scaleFactor: Float,
    ) {
        updateShapeLayer(layerId, debounced = true) {
            it.copy(
                widthNorm = (it.widthNorm * scaleFactor).coerceIn(MIN_SHAPE_SIZE_NORM, MAX_SHAPE_SIZE_NORM),
                heightNorm = (it.heightNorm * scaleFactor).coerceIn(MIN_SHAPE_SIZE_NORM, MAX_SHAPE_SIZE_NORM),
            )
        }
    }

    fun rotateShapeLayer(
        layerId: String,
        deltaDeg: Float,
    ) {
        updateShapeLayer(layerId, debounced = true) { layer ->
            val raw = normalizeAngle(layer.rotationDeg + deltaDeg)
            val snapped = if (abs(raw) <= ROTATION_SNAP_THRESHOLD_DEG) 0f else raw
            layer.copy(rotationDeg = snapped)
        }
    }

    fun setShapeFillColorHex(
        layerId: String,
        colorHex: String?,
    ) {
        updateShapeLayer(layerId) { it.copy(fillColorHex = colorHex) }
    }

    fun setShapeStrokeColorHex(
        layerId: String,
        colorHex: String?,
    ) {
        updateShapeLayer(layerId) { it.copy(strokeColorHex = colorHex) }
    }

    fun setShapeStrokeWidthDp(
        layerId: String,
        widthDp: Float,
    ) {
        updateShapeLayer(layerId, debounced = true) {
            it.copy(strokeWidthDp = widthDp.coerceIn(MIN_STROKE_WIDTH_DP, MAX_STROKE_WIDTH_DP))
        }
    }

    fun deleteShapeLayer(layerId: String) {
        val currentSlide = _uiState.value.slide ?: return
        val updated = currentSlide.copy(shapeLayers = currentSlide.shapeLayers.filterNot { it.id == layerId })
        _uiState.update { state ->
            state.copy(
                slide = updated,
                selectedShapeLayerId =
                    if (state.selectedShapeLayerId == layerId) null else state.selectedShapeLayerId,
            )
        }
        persist(updated)
    }

    /**
     * Moves any foreground overlay (`TextLayer`, `ImageLayer`, or `ShapeLayer`) one step forward
     * in the unified `zIndex` stack.
     */
    fun bringOverlayForward(overlayId: String) {
        reorderOverlay(overlayId, delta = 1)
    }

    /**
     * Moves any foreground overlay (`TextLayer`, `ImageLayer`, or `ShapeLayer`) one step backward
     * in the unified `zIndex` stack.
     */
    fun sendOverlayBackward(overlayId: String) {
        reorderOverlay(overlayId, delta = -1)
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
        updateTextLayer(layerId, debounced = true) {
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
        updateTextLayer(layerId, debounced = true) {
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
        updateTextLayer(layerId, debounced = true) { layer ->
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

    fun setTextLayerPillColorHex(
        layerId: String,
        colorHex: String?,
    ) {
        updateTextLayer(layerId) { it.copy(pillColorHex = colorHex) }
    }

    fun setTextLayerOutlineColorHex(
        layerId: String,
        colorHex: String?,
    ) {
        updateTextLayer(layerId) { it.copy(outlineColorHex = colorHex) }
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
        pendingPersistJob?.cancel()
        val current = _uiState.value.slide ?: return null
        persistImmediate(current)
        return current
    }

    private fun updateTextLayer(
        layerId: String,
        debounced: Boolean = false,
        transform: (TextLayer) -> TextLayer,
    ) {
        updateSlide(debounced = debounced) { current ->
            val index = current.textLayers.indexOfFirst { it.id == layerId }
            if (index < 0) return@updateSlide current
            val updatedLayers = current.textLayers.toMutableList()
            updatedLayers[index] = transform(updatedLayers[index])
            current.copy(textLayers = updatedLayers)
        }
    }

    private fun updateImageLayer(
        layerId: String,
        debounced: Boolean = false,
        transform: (ImageLayer) -> ImageLayer,
    ) {
        updateSlide(debounced = debounced) { current ->
            val index = current.imageLayers.indexOfFirst { it.id == layerId }
            if (index < 0) return@updateSlide current
            val updatedLayers = current.imageLayers.toMutableList()
            updatedLayers[index] = transform(updatedLayers[index])
            current.copy(imageLayers = updatedLayers)
        }
    }

    private fun updateShapeLayer(
        layerId: String,
        debounced: Boolean = false,
        transform: (ShapeLayer) -> ShapeLayer,
    ) {
        updateSlide(debounced = debounced) { current ->
            val index = current.shapeLayers.indexOfFirst { it.id == layerId }
            if (index < 0) return@updateSlide current
            val updatedLayers = current.shapeLayers.toMutableList()
            updatedLayers[index] = transform(updatedLayers[index])
            current.copy(shapeLayers = updatedLayers)
        }
    }

    private fun reorderOverlay(
        overlayId: String,
        delta: Int,
    ) {
        updateSlide { current ->
            val ordered = current.orderedOverlays().toMutableList()
            val index = ordered.indexOfFirst { it.id == overlayId }
            if (index < 0) return@updateSlide current
            val targetIndex = (index + delta).coerceIn(0, ordered.lastIndex)
            if (targetIndex == index) return@updateSlide current
            val moved = ordered.removeAt(index)
            ordered.add(targetIndex, moved)

            val newZById = ordered.mapIndexed { z, item -> item.id to z }.toMap()
            current.copy(
                textLayers = current.textLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
                imageLayers = current.imageLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
                shapeLayers = current.shapeLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
            )
        }
    }

    private fun updateSlide(
        debounced: Boolean = false,
        transform: (SlideItem) -> SlideItem,
    ) {
        var changedSlide: SlideItem? = null
        _uiState.update { state ->
            val current = state.slide ?: return@update state
            val updated = transform(current)
            if (updated == current) return@update state
            changedSlide = updated
            state.copy(slide = updated)
        }
        changedSlide?.let { slide ->
            if (debounced) {
                schedulePersist(slide)
            } else {
                persist(slide)
            }
        }
    }

    private fun schedulePersist(slide: SlideItem) {
        val dispatcher = ioDispatcher
        if (dispatcher == null || persistDebounceMs <= 0L) {
            persistImmediate(slide)
            return
        }
        val projectId = _uiState.value.activeProjectId
        pendingPersistJob?.cancel()
        pendingPersistJob =
            viewModelScope.launch(dispatcher) {
                delay(persistDebounceMs)
                writeSlideToStorage(projectId, slide)
            }
    }

    private fun persist(slide: SlideItem) {
        val dispatcher = ioDispatcher
        if (dispatcher == null) {
            persistImmediate(slide)
            return
        }
        val projectId = _uiState.value.activeProjectId
        pendingPersistJob?.cancel()
        pendingPersistJob =
            viewModelScope.launch(dispatcher) {
                writeSlideToStorage(projectId, slide)
            }
    }

    private fun persistImmediate(slide: SlideItem) {
        val projectId = _uiState.value.activeProjectId
        writeSlideToStorage(projectId, slide)
    }

    private fun writeSlideToStorage(
        projectId: String?,
        slide: SlideItem,
    ) {
        if (projectId != null) {
            projectRepository?.saveSlide(projectId, slide, addToSlideshowIfMissing = true)
        } else {
            draftManager?.saveDraftSlide(slide)
        }
    }

    private fun backgroundRequiresDithering(background: CanvasBackground): Boolean {
        val exactPrimaries =
            setOf("#000000", "#FFFFFF", "#FFFF00", "#FF0000", "#00FF00", "#0000FF")
        return when (background) {
            CanvasBackground.Photo -> false
            is CanvasBackground.Solid -> background.colorHex.uppercase() !in exactPrimaries
            is CanvasBackground.Gradient -> true
        }
    }

    private fun normalizeAngle(angleDeg: Float): Float {
        var normalized = angleDeg % 360f
        if (normalized > 180f) normalized -= 360f
        if (normalized < -180f) normalized += 360f
        return normalized
    }
}
