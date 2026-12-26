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
    fun parseHexToRgb(hex: String): IntArray = EInkPalette.parseHexToRgb(hex)

    /**
     * Renders a solid opaque ARGB buffer of size `width * height`.
     */
    fun renderSolidArgb(
        width: Int,
        height: Int,
        colorHex: String,
    ): IntArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE) { "Dimensions too large: ${width}x$height" }
        val color = EInkPalette.parseHexToArgb(colorHex)
        return IntArray(total.toInt()).apply { fill(color) }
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
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE) { "Dimensions too large: ${width}x$height" }
        val stops = CanvasBackground.clampGradientStops(colorsHex).map(::parseHexToRgb)
        val segmentCount = stops.size - 1
        val maxX = (width - 1).coerceAtLeast(1).toDouble()
        val maxY = (height - 1).coerceAtLeast(1).toDouble()

        val out = IntArray(total.toInt())
        when (direction) {
            GradientDirection.VERTICAL -> {
                for (y in 0 until height) {
                    val color = sampleGradient(stops, segmentCount, (y / maxY).coerceIn(0.0, 1.0))
                    val rowOffset = y * width
                    out.fill(color, rowOffset, rowOffset + width)
                }
            }

            GradientDirection.HORIZONTAL -> {
                for (x in 0 until width) {
                    out[x] = sampleGradient(stops, segmentCount, (x / maxX).coerceIn(0.0, 1.0))
                }
                for (y in 1 until height) {
                    System.arraycopy(out, 0, out, y * width, width)
                }
            }

            GradientDirection.DIAGONAL_TL_BR,
            GradientDirection.DIAGONAL_TR_BL,
            -> {
                for (y in 0 until height) {
                    val ny = y / maxY
                    val rowOffset = y * width
                    for (x in 0 until width) {
                        val nx = x / maxX
                        val t =
                            if (direction == GradientDirection.DIAGONAL_TL_BR) {
                                (nx + ny) * 0.5
                            } else {
                                ((1.0 - nx) + ny) * 0.5
                            }.coerceIn(0.0, 1.0)
                        out[rowOffset + x] = sampleGradient(stops, segmentCount, t)
                    }
                }
            }
        }
        return out
    }

    private fun sampleGradient(
        stops: List<IntArray>,
        segmentCount: Int,
        t: Double,
    ): Int {
        val scaled = t * segmentCount
        val segIdx = scaled.toInt().coerceIn(0, segmentCount - 1)
        val localT = (scaled - segIdx).coerceIn(0.0, 1.0)
        val startRgb = stops[segIdx]
        val endRgb = stops[segIdx + 1]
        val r = clampByte(startRgb[0] + (endRgb[0] - startRgb[0]) * localT)
        val g = clampByte(startRgb[1] + (endRgb[1] - startRgb[1]) * localT)
        val b = clampByte(startRgb[2] + (endRgb[2] - startRgb[2]) * localT)
        return packArgb(r, g, b)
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
