package com.tinta.core.model

import kotlinx.serialization.Serializable
import java.util.UUID

const val MIN_SWITCH_INTERVAL_SEC: Int = 30
const val MAX_SWITCH_INTERVAL_SEC: Int = 65_535
const val DEFAULT_SWITCH_INTERVAL_SEC: Int = 1_800
const val DEFAULT_MAX_SLIDESHOW_SLOTS: Int = 6
const val CURRENT_SCHEMA_VERSION: Int = 1

/**
 * Generates a random UUID string for projects, slides, and text layers.
 */
fun newEntityId(): String = UUID.randomUUID().toString()

/**
 * Clamps a slideshow switch interval to the hardware-supported uint16 range (`30..65535` seconds).
 */
fun clampSwitchInterval(seconds: Int): Int = seconds.coerceIn(MIN_SWITCH_INTERVAL_SEC, MAX_SWITCH_INTERVAL_SEC)

/**
 * Returns the leading slice of slides that will actually be uploaded to the display.
 */
fun <T> List<T>.activeSlidesForUpload(maxSlideshowSlots: Int = DEFAULT_MAX_SLIDESHOW_SLOTS): List<T> =
    take(maxSlideshowSlots.coerceAtLeast(0))

@Serializable
enum class PaletteType(
    val label: String,
) {
    CALIBRATED("Calibrated E-Ink"),
    SRGB("Exact sRGB"),
}

@Serializable
enum class DitherAlgorithm(
    val label: String,
) {
    FLOYD_STEINBERG("Floyd-Steinberg"),
    ATKINSON("Atkinson"),
    NONE("None (Sharp)"),
}

@Serializable
enum class ProcessingPreset(
    val label: String,
    val description: String,
    val palette: PaletteType,
    val dither: DitherAlgorithm,
    val useAppOptimizer: Boolean,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
) {
    PHOTO_CALIBRATED(
        label = "Photo (Vibrant)",
        description = "Calibrated palette + Floyd-Steinberg + E-Ink lift",
        palette = PaletteType.CALIBRATED,
        dither = DitherAlgorithm.FLOYD_STEINBERG,
        useAppOptimizer = false,
        brightness = 1.20f,
        contrast = 1.08f,
        saturation = 1.18f,
    ),
    ADAPTIVE_ATKINSON(
        label = "Adaptive (Atkinson)",
        description = "Adaptive E-Ink photo optimizer + Atkinson dither",
        palette = PaletteType.SRGB,
        dither = DitherAlgorithm.ATKINSON,
        useAppOptimizer = true,
        brightness = 1.00f,
        contrast = 1.00f,
        saturation = 1.00f,
    ),
    CRISP_GRAPHIC(
        label = "Graphic / Text",
        description = "Exact sRGB without dithering for crisp edges",
        palette = PaletteType.SRGB,
        dither = DitherAlgorithm.NONE,
        useAppOptimizer = false,
        brightness = 1.00f,
        contrast = 1.00f,
        saturation = 1.00f,
    ),
}

@Serializable
data class ImageAdjustments(
    val preset: ProcessingPreset = ProcessingPreset.PHOTO_CALIBRATED,
    val palette: PaletteType = preset.palette,
    val dither: DitherAlgorithm = preset.dither,
    val useAppOptimizer: Boolean = preset.useAppOptimizer,
    val brightness: Float = preset.brightness,
    val contrast: Float = preset.contrast,
    val saturation: Float = preset.saturation,
    val simulatePhysicalEInk: Boolean = true,
)

@Serializable
data class CropTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationDegrees: Int = 0,
)

/**
 * Per-project logical canvas orientation.
 *
 * Physical `inkcard-A0-6` panels are always `552 × 768` portrait buffers; landscape projects
 * edit in `768 × 552` logical space and rotate automatically during upload packing.
 */
@Serializable
enum class ProjectOrientation(
    val label: String,
    val shortLabel: String,
) {
    PORTRAIT("Portrait", "Portrait"),
    PORTRAIT_UPSIDE_DOWN("Upside-Down", "Upside-Down"),
    LANDSCAPE_CW("Landscape Right", "Landscape Right"),
    LANDSCAPE_CCW("Landscape Left", "Landscape Left"),
    ;

    val isLandscape: Boolean
        get() = this == LANDSCAPE_CW || this == LANDSCAPE_CCW

    val isPortrait: Boolean
        get() = !isLandscape

    fun logicalWidth(
        physicalWidth: Int,
        physicalHeight: Int,
    ): Int = if (isLandscape) physicalHeight else physicalWidth

    fun logicalHeight(
        physicalWidth: Int,
        physicalHeight: Int,
    ): Int = if (isLandscape) physicalWidth else physicalHeight

    fun logicalWidth(spec: TargetDeviceSpec): Int = logicalWidth(spec.width, spec.height)

    fun logicalHeight(spec: TargetDeviceSpec): Int = logicalHeight(spec.width, spec.height)

    fun aspectRatio(spec: TargetDeviceSpec = TargetDeviceSpec()): Float =
        logicalWidth(spec).toFloat() / logicalHeight(spec).coerceAtLeast(1).toFloat()

    /**
     * Cycles between `LANDSCAPE_CW` and `LANDSCAPE_CCW` when in landscape mode.
     */
    fun flippedLandscape(): ProjectOrientation =
        when (this) {
            PORTRAIT -> PORTRAIT
            PORTRAIT_UPSIDE_DOWN -> PORTRAIT_UPSIDE_DOWN
            LANDSCAPE_CW -> LANDSCAPE_CCW
            LANDSCAPE_CCW -> LANDSCAPE_CW
        }
}

/**
 * Stored in `project.json`.
 */
@Serializable
data class ProjectMetadata(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String = newEntityId(),
    val name: String,
    val targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
    val orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * Stored in `slideshow.json`.
 */
@Serializable
data class SlideshowConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val switchIntervalSec: Int = DEFAULT_SWITCH_INTERVAL_SEC,
    val slideOrder: List<String> = emptyList(),
) {
    /**
     * Returns the ordered slide IDs that fit within [maxSlideshowSlots].
     */
    fun activeSlidesForUpload(maxSlideshowSlots: Int = DEFAULT_MAX_SLIDESHOW_SLOTS): List<String> =
        slideOrder.activeSlidesForUpload(maxSlideshowSlots)
}

const val MIN_GRADIENT_STOPS: Int = 2
const val MAX_GRADIENT_STOPS: Int = 4

@Serializable
enum class GradientDirection(
    val label: String,
) {
    VERTICAL("Vertical"),
    HORIZONTAL("Horizontal"),
    DIAGONAL_TL_BR("Diagonal ↘"),
    DIAGONAL_TR_BL("Diagonal ↙"),
}

/**
 * Base canvas background for a slide.
 *
 * Defaults to [Photo] when [SlideItem.background] is `null` so v1.0 JSON files stay 100% compatible.
 */
@Serializable
sealed interface CanvasBackground {
    @Serializable
    data object Photo : CanvasBackground

    @Serializable
    data class Solid(
        val colorHex: String = "#FFFFFF",
    ) : CanvasBackground

    @Serializable
    data class Gradient(
        val colorsHex: List<String> = DEFAULT_GRADIENT_COLORS,
        val direction: GradientDirection = GradientDirection.VERTICAL,
    ) : CanvasBackground {
        /**
         * Returns between [MIN_GRADIENT_STOPS] and [MAX_GRADIENT_STOPS] stops so rendering is always
         * deterministic even if a JSON payload contains too few or too many entries.
         */
        fun clampedColors(): List<String> = clampGradientStops(colorsHex)
    }

    companion object {
        val DEFAULT_GRADIENT_COLORS: List<String> = listOf("#FFFF00", "#FF0000")

        /**
         * Creates a validated [Gradient] with stop count clamped to `2..4`.
         */
        fun gradient(
            colorsHex: List<String>,
            direction: GradientDirection = GradientDirection.VERTICAL,
        ): Gradient =
            Gradient(
                colorsHex = clampGradientStops(colorsHex),
                direction = direction,
            )

        /**
         * Clamps any stop list into `2..4` hex strings.
         */
        fun clampGradientStops(colorsHex: List<String>): List<String> =
            when {
                colorsHex.isEmpty() -> DEFAULT_GRADIENT_COLORS
                colorsHex.size == 1 -> listOf(colorsHex[0], colorsHex[0])
                colorsHex.size > MAX_GRADIENT_STOPS -> colorsHex.take(MAX_GRADIENT_STOPS)
                else -> colorsHex
            }
    }
}

/**
 * Stored in `slides/<slide-uuid>.json`.
 */
@Serializable
data class SlideItem(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String = newEntityId(),
    val label: String,
    val sourceFile: String = "$id.jpg",
    val thumbFile: String = "$id.thumb.png",
    val sourceWidth: Int,
    val sourceHeight: Int,
    val transform: CropTransform = CropTransform(),
    val adjustments: ImageAdjustments = ImageAdjustments(),
    val textLayers: List<TextLayer> = emptyList(),
    val imageLayers: List<ImageLayer> = emptyList(),
    val shapeLayers: List<ShapeLayer> = emptyList(),
    val background: CanvasBackground? = null,
    val orientation: ProjectOrientation? = null,
) {
    /**
     * Effective orientation for this individual slide, falling back to [projectFallback]
     * (default [ProjectOrientation.PORTRAIT]) for legacy JSON files that predate per-slide
     * orientation.
     */
    fun effectiveOrientation(projectFallback: ProjectOrientation = ProjectOrientation.PORTRAIT): ProjectOrientation =
        orientation ?: projectFallback

    /**
     * Effective background, treating legacy `null` values as [CanvasBackground.Photo].
     */
    val effectiveBackground: CanvasBackground
        get() = background ?: CanvasBackground.Photo

    /**
     * True when this slide uses a photo background rather than a solid/gradient signboard.
     */
    val usesPhotoBackground: Boolean
        get() = effectiveBackground is CanvasBackground.Photo

    /**
     * True when the slide has any foreground text, image, or shape overlay.
     */
    val hasOverlays: Boolean
        get() = textLayers.isNotEmpty() || imageLayers.isNotEmpty() || shapeLayers.isNotEmpty()

    /**
     * Next unused `zIndex` for appending a new foreground overlay on top of the stack.
     */
    val nextOverlayZIndex: Int
        get() {
            val allZ =
                buildList {
                    shapeLayers.forEach { add(it.zIndex) }
                    imageLayers.forEach { add(it.zIndex) }
                    textLayers.forEach { add(it.zIndex) }
                }
            return (allZ.maxOrNull() ?: -1) + 1
        }

    /**
     * Returns all foreground overlays sorted back-to-front by [CanvasOverlay.zIndex].
     * Ties preserve a deterministic default order: shapes, then images, then text.
     */
    fun orderedOverlays(): List<CanvasOverlay> =
        buildList {
            shapeLayers.forEach { add(CanvasOverlay.Shape(it)) }
            imageLayers.forEach { add(CanvasOverlay.Image(it)) }
            textLayers.forEach { add(CanvasOverlay.Text(it)) }
        }.sortedBy { it.zIndex }
}
