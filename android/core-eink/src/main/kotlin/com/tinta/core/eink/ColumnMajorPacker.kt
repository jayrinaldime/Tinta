package com.tinta.core.eink

import com.tinta.core.model.ProjectOrientation

/**
 * Packs row-major 6-color palette indices into column-major 4 bpp hardware bytes.
 *
 * Matches `bitmapToBytesForBadgeSixColor552x768` / `scripts/upload_image.py`:
 * - Column-major scan: `x = 0..width-1` (left to right), `y = 0..height-1` step 2 (top to bottom)
 * - Even `y` -> high nibble (`(code shl 4) and 0xF0`)
 * - Odd `y` -> low nibble (`code and 0x0F`)
 * - Uses [EInkPalette.HARDWARE_CODES] (`Green -> 0x6`, `Blue -> 0x5`)
 * - Produces exact `211,968` bytes for `552 × 768`
 */
object ColumnMajorPacker {
    const val EXPECTED_552X768_BYTES: Int = 211_968

    /**
     * Rotates row-major logical palette [indices] into the physical portrait buffer layout
     * required by the hardware panel (`552 × 768`).
     *
     * Note: for [ProjectOrientation.PORTRAIT] with an exact-sized input array, returns [indices]
     * directly without copying; callers should treat the returned array as read-only.
     */
    fun rotateForPhysicalBuffer(
        indices: IntArray,
        physicalWidth: Int = EInkPalette.DEFAULT_WIDTH,
        physicalHeight: Int = EInkPalette.DEFAULT_HEIGHT,
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ): IntArray {
        require(physicalWidth > 0 && physicalHeight > 0) {
            "Dimensions must be positive: ${physicalWidth}x$physicalHeight"
        }
        val logicalWidth = orientation.logicalWidth(physicalWidth, physicalHeight)
        val logicalHeight = orientation.logicalHeight(physicalWidth, physicalHeight)
        val expectedPixelsLong = logicalWidth.toLong() * logicalHeight.toLong()
        require(expectedPixelsLong <= Int.MAX_VALUE && indices.size.toLong() >= expectedPixelsLong) {
            "Expected at least $expectedPixelsLong indices for ${logicalWidth}x$logicalHeight, got ${indices.size}"
        }
        val expectedPixels = expectedPixelsLong.toInt()
        if (orientation == ProjectOrientation.PORTRAIT) {
            return if (indices.size == expectedPixels) indices else indices.copyOf(expectedPixels)
        }

        val out = IntArray(expectedPixels)
        when (orientation) {
            ProjectOrientation.PORTRAIT_UPSIDE_DOWN -> {
                // 180° rotation: (x, y) in logical (552x768) -> (W - 1 - x, H - 1 - y) in physical (552x768)
                for (y in 0 until logicalHeight) {
                    val srcRow = y * logicalWidth
                    val dstRow = (physicalHeight - 1 - y) * physicalWidth
                    for (x in 0 until logicalWidth) {
                        out[dstRow + (physicalWidth - 1 - x)] = indices[srcRow + x]
                    }
                }
            }

            ProjectOrientation.LANDSCAPE_CW -> {
                // 90° clockwise: (x, y) in logical (768x552) -> (logicalH - 1 - y, x) in physical (552x768)
                for (y in 0 until logicalHeight) {
                    val srcRow = y * logicalWidth
                    val dstX = logicalHeight - 1 - y
                    for (x in 0 until logicalWidth) {
                        out[x * physicalWidth + dstX] = indices[srcRow + x]
                    }
                }
            }

            ProjectOrientation.LANDSCAPE_CCW -> {
                // 90° counter-clockwise (270° CW): (x, y) in logical (768x552) -> (y, logicalW - 1 - x) in physical
                for (y in 0 until logicalHeight) {
                    val srcRow = y * logicalWidth
                    val dstX = y
                    for (x in 0 until logicalWidth) {
                        val dstY = logicalWidth - 1 - x
                        out[dstY * physicalWidth + dstX] = indices[srcRow + x]
                    }
                }
            }

            ProjectOrientation.PORTRAIT -> Unit
        }
        return out
    }

    /**
     * Rotates logical [indices] according to [orientation] and packs them into the physical
     * column-major 4 bpp hardware byte array (`211,968` bytes for `552 × 768`).
     */
    fun pack4bppWithOrientation(
        indices: IntArray,
        physicalWidth: Int = EInkPalette.DEFAULT_WIDTH,
        physicalHeight: Int = EInkPalette.DEFAULT_HEIGHT,
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ): ByteArray {
        val physicalIndices = rotateForPhysicalBuffer(indices, physicalWidth, physicalHeight, orientation)
        return pack4bpp(physicalIndices, physicalWidth, physicalHeight)
    }

    fun pack4bpp(
        indices: IntArray,
        width: Int = EInkPalette.DEFAULT_WIDTH,
        height: Int = EInkPalette.DEFAULT_HEIGHT,
    ): ByteArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        require(height % 2 == 0) { "Height must be even for 2-pixel vertical nibble packing: $height" }
        val expectedPixelsLong = width.toLong() * height.toLong()
        require(expectedPixelsLong <= Int.MAX_VALUE && indices.size.toLong() >= expectedPixelsLong) {
            "Expected at least $expectedPixelsLong indices for ${width}x$height, got ${indices.size}"
        }
        val expectedPixels = expectedPixelsLong.toInt()

        val out = ByteArray(expectedPixels / 2)
        var pos = 0
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                val cHi = indices[y * width + x]
                val cLo = indices[(y + 1) * width + x]
                val hi = EInkPalette.hardwareCode(cHi) and 0x0F
                val lo = EInkPalette.hardwareCode(cLo) and 0x0F
                out[pos] = ((hi shl 4) or lo).toByte()
                pos++
                y += 2
            }
        }
        return out
    }
}
