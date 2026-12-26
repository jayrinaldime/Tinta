package com.tinta.core.eink

import com.tinta.core.model.DitherAlgorithm
import kotlin.math.roundToInt

/**
 * Pure-JVM 6-color E-Ink quantization and error-diffusion dithering engine.
 *
 * Ports `FLOYD_STEINBERG` (serpentine, 0.85 damping, weighted RGB), `ATKINSON` (1/8 error to
 * 6 neighbors = 75%), and `NONE` (nearest Euclidean RGB) from `scripts/upload_image_app_algo.py`.
 */
object EInkDitherer {
    /**
     * Quantizes an ARGB buffer of size [width] x [height] to palette indices (`0..palette.lastIndex`).
     */
    fun quantize(
        argb: IntArray,
        width: Int,
        height: Int,
        palette: Array<IntArray>,
        algorithm: DitherAlgorithm,
    ): IntArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE && argb.size.toLong() >= total) {
            "Expected at least ${width}x$height ($total) pixels, got ${argb.size}"
        }
        require(palette.isNotEmpty()) { "Palette must not be empty" }

        val nPx = total.toInt()
        val indices = IntArray(nPx)
        when (algorithm) {
            DitherAlgorithm.NONE -> quantizeNearest(argb, nPx, palette, indices)
            DitherAlgorithm.ATKINSON -> quantizeAtkinson(argb, width, height, palette, indices)
            DitherAlgorithm.FLOYD_STEINBERG -> quantizeFloydSteinberg(argb, width, height, palette, indices)
        }
        return indices
    }

    /**
     * Converts quantized palette [indices] into an opaque ARGB preview buffer using [palette].
     */
    fun indicesToArgb(
        indices: IntArray,
        palette: Array<IntArray>,
    ): IntArray {
        val out = IntArray(indices.size)
        for (i in indices.indices) {
            out[i] = EInkPalette.argbOf(palette, indices[i])
        }
        return out
    }

    private fun quantizeAtkinson(
        argb: IntArray,
        width: Int,
        height: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        // 3 rolling error rows (current y, y+1, y+2) keep memory at ~72 KB instead of ~10.2 MB.
        var errR0 = DoubleArray(width)
        var errG0 = DoubleArray(width)
        var errB0 = DoubleArray(width)
        var errR1 = DoubleArray(width)
        var errG1 = DoubleArray(width)
        var errB1 = DoubleArray(width)
        var errR2 = DoubleArray(width)
        var errG2 = DoubleArray(width)
        var errB2 = DoubleArray(width)

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val px = argb[idx]
                val r = argbRed(px).toDouble() + errR0[x]
                val g = argbGreen(px).toDouble() + errG0[x]
                val b = argbBlue(px).toDouble() + errB0[x]
                val ci =
                    EInkPalette.nearestIndex(
                        palette = palette,
                        r = clampByte(r),
                        g = clampByte(g),
                        b = clampByte(b),
                        weighted = false,
                    )
                val rgb = palette[ci]
                indices[idx] = ci
                val er = (r - rgb[0]) / 8.0
                val eg = (g - rgb[1]) / 8.0
                val eb = (b - rgb[2]) / 8.0

                if (x + 1 < width) {
                    errR0[x + 1] += er
                    errG0[x + 1] += eg
                    errB0[x + 1] += eb
                }
                if (x + 2 < width) {
                    errR0[x + 2] += er
                    errG0[x + 2] += eg
                    errB0[x + 2] += eb
                }
                if (y + 1 < height) {
                    if (x - 1 >= 0) {
                        errR1[x - 1] += er
                        errG1[x - 1] += eg
                        errB1[x - 1] += eb
                    }
                    errR1[x] += er
                    errG1[x] += eg
                    errB1[x] += eb
                    if (x + 1 < width) {
                        errR1[x + 1] += er
                        errG1[x + 1] += eg
                        errB1[x + 1] += eb
                    }
                }
                if (y + 2 < height) {
                    errR2[x] += er
                    errG2[x] += eg
                    errB2[x] += eb
                }
            }
            // Rotate rolling buffers: row0 becomes recycled zeroed row2
            val tmpR = errR0
            val tmpG = errG0
            val tmpB = errB0
            errR0 = errR1
            errG0 = errG1
            errB0 = errB1
            errR1 = errR2
            errG1 = errG2
            errB1 = errB2
            tmpR.fill(0.0)
            tmpG.fill(0.0)
            tmpB.fill(0.0)
            errR2 = tmpR
            errG2 = tmpG
            errB2 = tmpB
        }
    }

    private fun quantizeFloydSteinberg(
        argb: IntArray,
        width: Int,
        height: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        val damp = 0.85
        var errR0 = DoubleArray(width)
        var errG0 = DoubleArray(width)
        var errB0 = DoubleArray(width)
        var errR1 = DoubleArray(width)
        var errG1 = DoubleArray(width)
        var errB1 = DoubleArray(width)

        for (y in 0 until height) {
            val direction = if ((y and 1) == 1) -1 else 1
            val startX = if (direction == 1) 0 else width - 1
            val endX = if (direction == 1) width else -1
            val row = y * width
            var x = startX
            while (x != endX) {
                val idx = row + x
                val px = argb[idx]
                val r = argbRed(px).toDouble() + errR0[x]
                val g = argbGreen(px).toDouble() + errG0[x]
                val b = argbBlue(px).toDouble() + errB0[x]
                val ci =
                    EInkPalette.nearestIndex(
                        palette = palette,
                        r = r.roundToInt(),
                        g = g.roundToInt(),
                        b = b.roundToInt(),
                        weighted = true,
                    )
                val rgb = palette[ci]
                indices[idx] = ci
                val er = (r - rgb[0]) * damp
                val eg = (g - rgb[1]) * damp
                val eb = (b - rgb[2]) * damp

                val nxFwd = x + direction
                if (nxFwd in 0 until width) {
                    errR0[nxFwd] += er * (7.0 / 16.0)
                    errG0[nxFwd] += eg * (7.0 / 16.0)
                    errB0[nxFwd] += eb * (7.0 / 16.0)
                }
                if (y + 1 < height) {
                    val nxBack = x - direction
                    if (nxBack in 0 until width) {
                        errR1[nxBack] += er * (3.0 / 16.0)
                        errG1[nxBack] += eg * (3.0 / 16.0)
                        errB1[nxBack] += eb * (3.0 / 16.0)
                    }
                    errR1[x] += er * (5.0 / 16.0)
                    errG1[x] += eg * (5.0 / 16.0)
                    errB1[x] += eb * (5.0 / 16.0)
                    if (nxFwd in 0 until width) {
                        errR1[nxFwd] += er * (1.0 / 16.0)
                        errG1[nxFwd] += eg * (1.0 / 16.0)
                        errB1[nxFwd] += eb * (1.0 / 16.0)
                    }
                }
                x += direction
            }
            val tmpR = errR0
            val tmpG = errG0
            val tmpB = errB0
            errR0 = errR1
            errG0 = errG1
            errB0 = errB1
            tmpR.fill(0.0)
            tmpG.fill(0.0)
            tmpB.fill(0.0)
            errR1 = tmpR
            errG1 = tmpG
            errB1 = tmpB
        }
    }

    private fun quantizeNearest(
        argb: IntArray,
        nPx: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        for (idx in 0 until nPx) {
            val px = argb[idx]
            indices[idx] =
                EInkPalette.nearestIndex(
                    palette = palette,
                    r = argbRed(px),
                    g = argbGreen(px),
                    b = argbBlue(px),
                    weighted = false,
                )
        }
    }
}
