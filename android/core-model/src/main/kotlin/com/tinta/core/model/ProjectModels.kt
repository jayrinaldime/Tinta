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
 * Stored in `project.json`.
 */
@Serializable
data class ProjectMetadata(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String = newEntityId(),
    val name: String,
    val targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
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
)
