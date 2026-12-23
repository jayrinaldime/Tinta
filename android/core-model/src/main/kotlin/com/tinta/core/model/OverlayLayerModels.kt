package com.tinta.core.model

import kotlinx.serialization.Serializable

/**
 * Foreground image overlay (logo, QR code, sticker, transparent PNG) composited above the single
 * canvas background and in unified [zIndex] order with [TextLayer] and [ShapeLayer] items.
 */
@Serializable
data class ImageLayer(
    val id: String = newEntityId(),
    val assetFileName: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.4f,
    val rotationDeg: Float = 0f,
    val zIndex: Int = 0,
)

/**
 * Geometric shape primitives supported by [ShapeLayer].
 */
@Serializable
enum class ShapeType(
    val label: String,
) {
    RECTANGLE("Rect"),
    ROUNDED_RECT("Rounded"),
    CIRCLE("Circle"),
    TRIANGLE("Triangle"),
    LINE("Line"),
    ARROW("Arrow"),
    ;

    /**
     * True for 1D stroke-only connectors (`LINE`, `ARROW`) that do not use a fill color.
     */
    val isLineLike: Boolean
        get() = this == LINE || this == ARROW
}

/**
 * Foreground geometric shape overlay with independent fill color (or `null` for transparent),
 * border/line color (or `null` for none), stroke thickness, and unified [zIndex] ordering.
 */
@Serializable
data class ShapeLayer(
    val id: String = newEntityId(),
    val type: ShapeType,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val widthNorm: Float = 0.35f,
    val heightNorm: Float = 0.25f,
    val rotationDeg: Float = 0f,
    val fillColorHex: String? = null,
    val strokeColorHex: String? = "#000000",
    val strokeWidthDp: Float = 4f,
    val zIndex: Int = 0,
)

/**
 * Unified discriminated wrapper used to composite and reorder all foreground overlays
 * ([TextLayer], [ImageLayer], [ShapeLayer]) in a single [zIndex] stack.
 */
sealed interface CanvasOverlay {
    val id: String
    val zIndex: Int

    data class Text(
        val layer: TextLayer,
    ) : CanvasOverlay {
        override val id: String get() = layer.id
        override val zIndex: Int get() = layer.zIndex
    }

    data class Image(
        val layer: ImageLayer,
    ) : CanvasOverlay {
        override val id: String get() = layer.id
        override val zIndex: Int get() = layer.zIndex
    }

    data class Shape(
        val layer: ShapeLayer,
    ) : CanvasOverlay {
        override val id: String get() = layer.id
        override val zIndex: Int get() = layer.zIndex
    }
}
