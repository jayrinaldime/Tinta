package com.tinta.core.eink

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

    fun pack4bpp(
        indices: IntArray,
        width: Int = EInkPalette.DEFAULT_WIDTH,
        height: Int = EInkPalette.DEFAULT_HEIGHT,
    ): ByteArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        require(height % 2 == 0) { "Height must be even for 2-pixel vertical nibble packing: $height" }
        val expectedPixels = width * height
        require(indices.size >= expectedPixels) {
            "Expected at least $expectedPixels indices for ${width}x$height, got ${indices.size}"
        }

        val out = ByteArray((expectedPixels + 1) / 2)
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
