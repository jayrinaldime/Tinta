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
        var bestDist = Long.MAX_VALUE
        for (i in palette.indices) {
            val rgb = palette[i]
            val dr = (r - rgb[0]).toLong()
            val dg = (g - rgb[1]).toLong()
            val db = (b - rgb[2]).toLong()
            val dist =
                if (weighted) {
                    30L * dr * dr + 59L * dg * dg + 11L * db * db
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
     * Strictly parses `#RGB`, `#RRGGBB`, or `#AARRGGBB` (with or without leading `#`) into a
     * packed opaque ARGB int (`0xFFRRGGBB`). Rejects leading signs and malformed characters,
     * falling back to solid white (`0xFFFFFFFF`).
     */
    fun parseHexToArgb(hex: String): Int {
        val cleaned = hex.trim().removePrefix("#")
        return when (cleaned.length) {
            3 -> {
                val r = cleaned[0].digitToIntOrNull(16) ?: return WHITE_ARGB
                val g = cleaned[1].digitToIntOrNull(16) ?: return WHITE_ARGB
                val b = cleaned[2].digitToIntOrNull(16) ?: return WHITE_ARGB
                packArgb((r shl 4) or r, (g shl 4) or g, (b shl 4) or b)
            }

            6 -> {
                val r = parseHexByte(cleaned, 0) ?: return WHITE_ARGB
                val g = parseHexByte(cleaned, 2) ?: return WHITE_ARGB
                val b = parseHexByte(cleaned, 4) ?: return WHITE_ARGB
                packArgb(r, g, b)
            }

            8 -> {
                // Validate alpha digits too so malformed 8-char strings fall back consistently.
                parseHexByte(cleaned, 0) ?: return WHITE_ARGB
                val r = parseHexByte(cleaned, 2) ?: return WHITE_ARGB
                val g = parseHexByte(cleaned, 4) ?: return WHITE_ARGB
                val b = parseHexByte(cleaned, 6) ?: return WHITE_ARGB
                packArgb(r, g, b)
            }

            else -> WHITE_ARGB
        }
    }

    /**
     * Strictly parses `#RGB`, `#RRGGBB`, or `#AARRGGBB` into `[r, g, b]` in `0..255`.
     * Falls back to white (`[255, 255, 255]`) on malformed input.
     */
    fun parseHexToRgb(hex: String): IntArray {
        val argb = parseHexToArgb(hex)
        return intArrayOf(argbRed(argb), argbGreen(argb), argbBlue(argb))
    }

    private fun parseHexByte(
        s: String,
        offset: Int,
    ): Int? {
        val hi = s[offset].digitToIntOrNull(16) ?: return null
        val lo = s[offset + 1].digitToIntOrNull(16) ?: return null
        return (hi shl 4) or lo
    }

    private const val WHITE_ARGB: Int = 0xFFFFFFFF.toInt()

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
        val argb = parseHexToArgb(hex)
        val idx = nearestIndex(SRGB_RGB, argbRed(argb), argbGreen(argb), argbBlue(argb), weighted = false)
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
