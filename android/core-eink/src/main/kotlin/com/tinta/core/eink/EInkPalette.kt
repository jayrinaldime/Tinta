package com.tinta.core.eink

import com.tinta.core.model.PaletteType

/**
 * Six-color E-Ink palette definitions and hardware nibble mapping for `inkcard-A0-6`.
 *
 * Palette index order matches `Zw` in the verified firmware protocol:
 * 0: Black (`0x0`), 1: White (`0x1`), 2: Yellow (`0x2`),
 * 3: Red (`0x3`), 4: Green (`0x6`), 5: Blue (`0x5`).
 * Note: hardware nibble code `0x4` is unused.
 */
object EInkPalette {
    const val COLOR_COUNT: Int = 6
    const val DEFAULT_WIDTH: Int = 552
    const val DEFAULT_HEIGHT: Int = 768

    /**
     * Exact sRGB reference palette (`Zw`).
     */
    val SRGB_RGB: Array<IntArray> =
        arrayOf(
            intArrayOf(0, 0, 0),
            intArrayOf(255, 255, 255),
            intArrayOf(255, 255, 0),
            intArrayOf(255, 0, 0),
            intArrayOf(0, 255, 0),
            intArrayOf(0, 0, 255),
        )

    /**
     * Measured E-Ink physical pigment palette (`CALIBRATED`).
     * Normalized from glare-free reference photo of `INKCARD_MAC_1`.
     */
    val CALIBRATED_RGB: Array<IntArray> =
        arrayOf(
            intArrayOf(46, 41, 49), // #2E2931
            intArrayOf(190, 196, 198), // #BEC4C6
            intArrayOf(206, 193, 22), // #CEC116
            intArrayOf(144, 51, 31), // #90331F
            intArrayOf(74, 100, 82), // #4A6452
            intArrayOf(22, 81, 166), // #1651A6
        )

    /**
     * Firmware nibble codes (`eS`) indexed by palette index `0..5`.
     * Green maps to `0x6` and Blue maps to `0x5`; `0x4` is unused.
     */
    val HARDWARE_CODES: IntArray = intArrayOf(0, 1, 2, 3, 6, 5)

    /**
     * Returns the RGB triplet array for the requested [PaletteType].
     */
    fun paletteFor(type: PaletteType): Array<IntArray> =
        when (type) {
            PaletteType.SRGB -> SRGB_RGB
            PaletteType.CALIBRATED -> CALIBRATED_RGB
        }

    /**
     * Finds the nearest palette index (`0..5`) for `(r, g, b)`.
     *
     * When [weighted] is true, uses perceptual luminance weights `(0.30, 0.59, 0.11)` matching
     * the official app's serpentine Floyd-Steinberg quantizer. Otherwise uses Euclidean RGB distance.
     */
    fun nearestIndex(
        palette: Array<IntArray>,
        r: Int,
        g: Int,
        b: Int,
        weighted: Boolean = false,
    ): Int {
        var bestIndex = 0
        var bestDist = Double.POSITIVE_INFINITY
        for (i in palette.indices) {
            val pr = palette[i][0]
            val pg = palette[i][1]
            val pb = palette[i][2]
            val dr = (r - pr).toDouble()
            val dg = (g - pg).toDouble()
            val db = (b - pb).toDouble()
            val dist =
                if (weighted) {
                    0.3 * dr * dr + 0.59 * dg * dg + 0.11 * db * db
                } else {
                    dr * dr + dg * dg + db * db
                }
            if (dist < bestDist) {
                bestDist = dist
                bestIndex = i
            }
        }
        return bestIndex
    }

    /**
     * Maps a hex color string (e.g. `"#FF8800"`, `"#F80"`, or `"FF8800"`) to the nearest
     * 6-color E-Ink pigment as an opaque ARGB int (`0xFFRRGGBB`).
     *
     * Always matches against [SRGB_RGB] so user-picked colors map deterministically to the
     * intended ink channel, and returns either [CALIBRATED_RGB] (when [simulatePhysical] is true)
     * or [SRGB_RGB] for sharp text/meme preview and encoding.
     */
    fun mapHexToNearestPigment(
        hex: String,
        simulatePhysical: Boolean = true,
    ): Int {
        val cleaned = hex.trim().removePrefix("#")
        val parsed =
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
        val idx = nearestIndex(SRGB_RGB, parsed[0], parsed[1], parsed[2], weighted = false)
        val out = if (simulatePhysical) CALIBRATED_RGB[idx] else SRGB_RGB[idx]
        return packArgb(out[0], out[1], out[2])
    }

    /**
     * Converts a palette index to an opaque ARGB int using [palette].
     */
    fun argbOf(
        palette: Array<IntArray>,
        index: Int,
    ): Int {
        val safeIdx = if (index in palette.indices) index else 0
        val rgb = palette[safeIdx]
        return packArgb(rgb[0], rgb[1], rgb[2])
    }

    /**
     * Returns the hardware 4-bit nibble code for palette index [index].
     */
    fun hardwareCode(index: Int): Int {
        val safeIdx = if (index in HARDWARE_CODES.indices) index else 0
        return HARDWARE_CODES[safeIdx]
    }
}

internal fun clampByte(value: Double): Int =
    when {
        value <= 0.0 -> 0
        value >= 255.0 -> 255
        else -> (value + 0.5).toInt()
    }

internal fun packArgb(
    r: Int,
    g: Int,
    b: Int,
    a: Int = 255,
): Int = ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

internal fun argbRed(argb: Int): Int = (argb ushr 16) and 0xFF

internal fun argbGreen(argb: Int): Int = (argb ushr 8) and 0xFF

internal fun argbBlue(argb: Int): Int = argb and 0xFF
