package com.tinta.core.eink

/**
 * Generates a crisp 6-color orientation and hardware nibble verification test card as an
 * opaque ARGB `IntArray` with zero Android dependencies.
 *
 * Matches the layout of `build_test_card` in `scripts/upload_image.py`:
 * - Black outer border and header bar (`TOP`)
 * - 6 labeled horizontal bars (`BLACK 0x0`, `WHITE 0x1`, `YELLOW 0x2`, `RED 0x3`, `GREEN 0x6`, `BLUE 0x5`)
 * - Footer markers (`LEFT` in red, `RIGHT` in blue, dimensions in center)
 */
object TestCardGenerator {
    private val COLOR_BLACK = packArgb(0, 0, 0)
    private val COLOR_WHITE = packArgb(255, 255, 255)
    private val COLOR_YELLOW = packArgb(255, 255, 0)
    private val COLOR_RED = packArgb(255, 0, 0)
    private val COLOR_GREEN = packArgb(0, 255, 0)
    private val COLOR_BLUE = packArgb(0, 0, 255)

    fun generateArgb(
        width: Int = EInkPalette.DEFAULT_WIDTH,
        height: Int = EInkPalette.DEFAULT_HEIGHT,
        label: String = "TINTA",
    ): IntArray {
        require(width >= 120 && height >= 160) { "Test card dimensions too small: ${width}x$height" }
        val buf = IntArray(width * height).apply { fill(COLOR_WHITE) }

        // Outer black border (thickness 6 scaled proportionally for smaller canvases)
        val border = (minOf(width, height) / 92).coerceIn(2, 6)
        fillRectOutline(buf, width, height, 0, 0, width - 1, height - 1, border, COLOR_BLACK)

        // Header bar
        val pad = (width * 12) / 552
        val headerBottom = (height * 92) / 768
        val headerScale = (width / 138).coerceIn(2, 4)
        fillRect(buf, width, height, pad, pad, width - 1 - pad, headerBottom, COLOR_BLACK)
        drawText(
            buf = buf,
            width = width,
            height = height,
            text = "TOP - ${label.uppercase()}",
            x = pad + (width * 16) / 552,
            y = pad + ((headerBottom - pad) - 7 * headerScale) / 2,
            scale = headerScale,
            color = COLOR_WHITE,
        )

        // 6 horizontal color bars
        val bars =
            listOf(
                Triple("BLACK 0X0", COLOR_BLACK, COLOR_WHITE),
                Triple("WHITE 0X1", COLOR_WHITE, COLOR_BLACK),
                Triple("YELLOW 0X2", COLOR_YELLOW, COLOR_BLACK),
                Triple("RED 0X3", COLOR_RED, COLOR_WHITE),
                Triple("GREEN 0X6", COLOR_GREEN, COLOR_BLACK),
                Triple("BLUE 0X5", COLOR_BLUE, COLOR_WHITE),
            )
        val barX0 = (width * 24) / 552
        val barX1 = width - 1 - barX0
        val topY = (height * 112) / 768
        val barH = (height * 84) / 768
        val gap = (height * 12) / 768
        val barStroke = (minOf(width, height) / 184).coerceIn(1, 3)
        val barScale = (width / 138).coerceIn(1, 4)

        for (i in bars.indices) {
            val (name, bg, fg) = bars[i]
            val y0 = topY + i * (barH + gap)
            val y1 = minOf(height - 1, y0 + barH)
            fillRect(buf, width, height, barX0, y0, barX1, y1, bg)
            fillRectOutline(buf, width, height, barX0, y0, barX1, y1, barStroke, COLOR_BLACK)
            drawText(
                buf = buf,
                width = width,
                height = height,
                text = name,
                x = barX0 + (width * 24) / 552,
                y = y0 + (barH - 7 * barScale) / 2,
                scale = barScale,
                color = fg,
            )
        }

        // Footer LEFT (red), dims (black on white), RIGHT (blue)
        val footY0 = (topY + bars.size * (barH + gap) + (height * 8) / 768).coerceAtMost(height - 20)
        val footY1 = (height - 1 - (height * 24) / 768).coerceAtLeast(footY0)
        val leftX1 = (width * 190) / 552
        val rightX0 = width - 1 - leftX1
        val footScale = (width / 184).coerceIn(1, 3)
        val footTextY = footY0 + ((footY1 - footY0) - 7 * footScale) / 2

        fillRect(buf, width, height, barX0, footY0, leftX1, footY1, COLOR_RED)
        drawText(buf, width, height, "LEFT", barX0 + (width * 24) / 552, footTextY, footScale, COLOR_WHITE)

        fillRect(buf, width, height, rightX0, footY0, barX1, footY1, COLOR_BLUE)
        drawText(buf, width, height, "RIGHT", rightX0 + (width * 24) / 552, footTextY, footScale, COLOR_WHITE)

        val dimLabel = "${width}X$height"
        val dimTextWidth = dimLabel.length * 6 * footScale - footScale
        val dimX = (width - dimTextWidth) / 2
        drawText(buf, width, height, dimLabel, dimX, footTextY, footScale, COLOR_BLACK)

        return buf
    }

    private fun fillRect(
        buf: IntArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        color: Int,
    ) {
        if (x0 > x1 || y0 > y1 || x1 < 0 || y1 < 0 || x0 >= width || y0 >= height) return
        val sx = x0.coerceIn(0, width - 1)
        val ex = x1.coerceIn(0, width - 1)
        val sy = y0.coerceIn(0, height - 1)
        val ey = y1.coerceIn(0, height - 1)
        for (y in sy..ey) {
            val row = y * width
            for (x in sx..ex) {
                buf[row + x] = color
            }
        }
    }

    private fun fillRectOutline(
        buf: IntArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        thickness: Int,
        color: Int,
    ) {
        fillRect(buf, width, height, x0, y0, x1, y0 + thickness - 1, color)
        fillRect(buf, width, height, x0, y1 - thickness + 1, x1, y1, color)
        fillRect(buf, width, height, x0, y0, x0 + thickness - 1, y1, color)
        fillRect(buf, width, height, x1 - thickness + 1, y0, x1, y1, color)
    }

    private fun drawText(
        buf: IntArray,
        width: Int,
        height: Int,
        text: String,
        x: Int,
        y: Int,
        scale: Int,
        color: Int,
    ) {
        var cursorX = x
        for (ch in text) {
            val glyph = FONT_5X7[ch] ?: FONT_5X7[' '] ?: continue
            for (row in 0 until 7) {
                val bits = glyph[row]
                for (col in 0 until 5) {
                    if (((bits ushr (4 - col)) and 1) != 0) {
                        val px0 = cursorX + col * scale
                        val py0 = y + row * scale
                        if (px0 < width && py0 < height && px0 + scale > 0 && py0 + scale > 0) {
                            fillRect(buf, width, height, px0, py0, px0 + scale - 1, py0 + scale - 1, color)
                        }
                    }
                }
            }
            cursorX += 6 * scale
        }
    }

    // Minimal 5x7 uppercase bitmap font (5 bits per row, 7 rows per glyph)
    private val FONT_5X7: Map<Char, IntArray> =
        mapOf(
            ' ' to intArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
            '-' to intArrayOf(0x00, 0x00, 0x00, 0x1F, 0x00, 0x00, 0x00),
            '0' to intArrayOf(0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E),
            '1' to intArrayOf(0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E),
            '2' to intArrayOf(0x0E, 0x11, 0x01, 0x02, 0x04, 0x08, 0x1F),
            '3' to intArrayOf(0x1F, 0x02, 0x04, 0x02, 0x01, 0x11, 0x0E),
            '4' to intArrayOf(0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02),
            '5' to intArrayOf(0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E),
            '6' to intArrayOf(0x06, 0x08, 0x10, 0x1E, 0x11, 0x11, 0x0E),
            '7' to intArrayOf(0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08),
            '8' to intArrayOf(0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E),
            '9' to intArrayOf(0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C),
            'A' to intArrayOf(0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11),
            'B' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E),
            'C' to intArrayOf(0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E),
            'D' to intArrayOf(0x1C, 0x12, 0x11, 0x11, 0x11, 0x12, 0x1C),
            'E' to intArrayOf(0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F),
            'F' to intArrayOf(0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10),
            'G' to intArrayOf(0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F),
            'H' to intArrayOf(0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11),
            'I' to intArrayOf(0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E),
            'J' to intArrayOf(0x07, 0x02, 0x02, 0x02, 0x12, 0x12, 0x0C),
            'K' to intArrayOf(0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11),
            'L' to intArrayOf(0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F),
            'M' to intArrayOf(0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11),
            'N' to intArrayOf(0x11, 0x11, 0x19, 0x15, 0x13, 0x11, 0x11),
            'O' to intArrayOf(0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E),
            'P' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10),
            'Q' to intArrayOf(0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D),
            'R' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11),
            'S' to intArrayOf(0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E),
            'T' to intArrayOf(0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04),
            'U' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E),
            'V' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04),
            'W' to intArrayOf(0x11, 0x11, 0x11, 0x15, 0x15, 0x15, 0x0A),
            'X' to intArrayOf(0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11),
            'Y' to intArrayOf(0x11, 0x11, 0x0A, 0x04, 0x04, 0x04, 0x04),
            'Z' to intArrayOf(0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F),
        )
}
