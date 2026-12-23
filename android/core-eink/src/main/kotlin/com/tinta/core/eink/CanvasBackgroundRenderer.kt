package com.tinta.core.eink

import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.GradientDirection

/**
 * Pure JVM renderer for solid color and multi-stop (2–4 stop) linear gradient signboard backgrounds.
 */
object CanvasBackgroundRenderer {
    /**
     * Parses a `#RGB`, `#RRGGBB`, or `#AARRGGBB` hex string (with or without leading `#`)
     * into an `[r, g, b]` array in `0..255`. Falls back to white on malformed input.
     */
    fun parseHexToRgb(hex: String): IntArray {
        val cleaned = hex.trim().removePrefix("#")
        return runCatching {
            when (cleaned.length) {
                3 -> {
                    val r = cleaned[0].digitToInt(16)
                    val g = cleaned[1].digitToInt(16)
                    val b = cleaned[2].digitToInt(16)
                    intArrayOf((r shl 4) or r, (g shl 4) or g, (b shl 4) or b)
                }

                6 -> {
                    intArrayOf(
                        cleaned.substring(0, 2).toInt(16),
                        cleaned.substring(2, 4).toInt(16),
                        cleaned.substring(4, 6).toInt(16),
                    )
                }

                8 -> {
                    intArrayOf(
                        cleaned.substring(2, 4).toInt(16),
                        cleaned.substring(4, 6).toInt(16),
                        cleaned.substring(6, 8).toInt(16),
                    )
                }

                else -> {
                    intArrayOf(255, 255, 255)
                }
            }
        }.getOrElse { intArrayOf(255, 255, 255) }
    }

    /**
     * Renders a solid opaque ARGB buffer of size `width * height`.
     */
    fun renderSolidArgb(
        width: Int,
        height: Int,
        colorHex: String,
    ): IntArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val rgb = parseHexToRgb(colorHex)
        val color = packArgb(rgb[0], rgb[1], rgb[2])
        return IntArray(width * height) { color }
    }

    /**
     * Renders a deterministic 2–4 stop linear gradient into an opaque ARGB buffer.
     *
     * Stops are clamped via [CanvasBackground.clampGradientStops] and spaced evenly across
     * `t in [0.0, 1.0]`.
     */
    fun renderGradientArgb(
        width: Int,
        height: Int,
        colorsHex: List<String>,
        direction: GradientDirection = GradientDirection.VERTICAL,
    ): IntArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val stops = CanvasBackground.clampGradientStops(colorsHex).map(::parseHexToRgb)
        val segmentCount = stops.size - 1
        val maxX = (width - 1).coerceAtLeast(1).toDouble()
        val maxY = (height - 1).coerceAtLeast(1).toDouble()

        val out = IntArray(width * height)
        for (y in 0 until height) {
            val ny = y / maxY
            val rowOffset = y * width
            for (x in 0 until width) {
                val nx = x / maxX
                val t =
                    when (direction) {
                        GradientDirection.VERTICAL -> ny
                        GradientDirection.HORIZONTAL -> nx
                        GradientDirection.DIAGONAL_TL_BR -> (nx + ny) * 0.5
                        GradientDirection.DIAGONAL_TR_BL -> ((1.0 - nx) + ny) * 0.5
                    }.coerceIn(0.0, 1.0)

                val scaled = t * segmentCount
                val segIdx = scaled.toInt().coerceIn(0, segmentCount - 1)
                val localT = (scaled - segIdx).coerceIn(0.0, 1.0)
                val startRgb = stops[segIdx]
                val endRgb = stops[segIdx + 1]

                val r = clampByte(startRgb[0] + (endRgb[0] - startRgb[0]) * localT)
                val g = clampByte(startRgb[1] + (endRgb[1] - startRgb[1]) * localT)
                val b = clampByte(startRgb[2] + (endRgb[2] - startRgb[2]) * localT)
                out[rowOffset + x] = packArgb(r, g, b)
            }
        }
        return out
    }

    /**
     * Renders any non-photo [CanvasBackground] (`Solid` or `Gradient`) to an opaque ARGB buffer.
     * For [CanvasBackground.Photo], returns solid white as the base canvas color.
     */
    fun renderBackgroundArgb(
        width: Int,
        height: Int,
        background: CanvasBackground,
    ): IntArray =
        when (background) {
            CanvasBackground.Photo -> renderSolidArgb(width, height, "#FFFFFF")
            is CanvasBackground.Solid -> renderSolidArgb(width, height, background.colorHex)
            is CanvasBackground.Gradient ->
                renderGradientArgb(width, height, background.clampedColors(), background.direction)
        }
}
