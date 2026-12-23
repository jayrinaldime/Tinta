package com.tinta.core.eink

import com.tinta.core.model.DitherAlgorithm

/**
 * Pure-JVM 6-color E-Ink quantization and error-diffusion dithering engine.
 *
 * Ports `FLOYD_STEINBERG` (serpentine, 0.85 damping, weighted RGB), `ATKINSON` (1/8 error to
 * 6 neighbors = 75%), and `NONE` (nearest Euclidean RGB) from `scripts/upload_image_app_algo.py`.
 */
object EInkDitherer {
    private val ATKINSON_OFFSETS: Array<IntArray> =
        arrayOf(
            intArrayOf(1, 0),
            intArrayOf(2, 0),
            intArrayOf(-1, 1),
            intArrayOf(0, 1),
            intArrayOf(1, 1),
            intArrayOf(0, 2),
        )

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
        val nPx = width * height
        require(width > 0 && height > 0 && argb.size >= nPx) {
            "Expected at least ${width}x$height ($nPx) pixels, got ${argb.size}"
        }
        require(palette.isNotEmpty()) { "Palette must not be empty" }

        val bufR = DoubleArray(nPx)
        val bufG = DoubleArray(nPx)
        val bufB = DoubleArray(nPx)
        for (i in 0 until nPx) {
            val px = argb[i]
            bufR[i] = argbRed(px).toDouble()
            bufG[i] = argbGreen(px).toDouble()
            bufB[i] = argbBlue(px).toDouble()
        }

        val indices = IntArray(nPx)
        when (algorithm) {
            DitherAlgorithm.ATKINSON -> quantizeAtkinson(bufR, bufG, bufB, width, height, palette, indices)
            DitherAlgorithm.FLOYD_STEINBERG -> quantizeFloydSteinberg(bufR, bufG, bufB, width, height, palette, indices)
            DitherAlgorithm.NONE -> quantizeNearest(bufR, bufG, bufB, nPx, palette, indices)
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
        bufR: DoubleArray,
        bufG: DoubleArray,
        bufB: DoubleArray,
        width: Int,
        height: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val r = bufR[idx]
                val g = bufG[idx]
                val b = bufB[idx]
                val ci =
                    EInkPalette.nearestIndex(
                        palette = palette,
                        r = clampByte(r),
                        g = clampByte(g),
                        b = clampByte(b),
                        weighted = false,
                    )
                val pr = palette[ci][0]
                val pg = palette[ci][1]
                val pb = palette[ci][2]
                indices[idx] = ci
                val er = (r - pr) / 8.0
                val eg = (g - pg) / 8.0
                val eb = (b - pb) / 8.0
                for (offset in ATKINSON_OFFSETS) {
                    val nx = x + offset[0]
                    val ny = y + offset[1]
                    if (nx in 0 until width && ny < height) {
                        val nIdx = ny * width + nx
                        bufR[nIdx] += er
                        bufG[nIdx] += eg
                        bufB[nIdx] += eb
                    }
                }
            }
        }
    }

    private fun quantizeFloydSteinberg(
        bufR: DoubleArray,
        bufG: DoubleArray,
        bufB: DoubleArray,
        width: Int,
        height: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        val damp = 0.85
        for (y in 0 until height) {
            val direction = if ((y and 1) == 1) -1 else 1
            val startX = if (direction == 1) 0 else width - 1
            val endX = if (direction == 1) width else -1
            val row = y * width
            var x = startX
            while (x != endX) {
                val idx = row + x
                val r = bufR[idx]
                val g = bufG[idx]
                val b = bufB[idx]
                val ci =
                    EInkPalette.nearestIndex(
                        palette = palette,
                        r = r.toInt(),
                        g = g.toInt(),
                        b = b.toInt(),
                        weighted = true,
                    )
                val pr = palette[ci][0]
                val pg = palette[ci][1]
                val pb = palette[ci][2]
                indices[idx] = ci
                val er = (r - pr) * damp
                val eg = (g - pg) * damp
                val eb = (b - pb) * damp
                diffuse(bufR, bufG, bufB, width, height, x + direction, y, er, eg, eb, 7.0 / 16.0)
                diffuse(bufR, bufG, bufB, width, height, x - direction, y + 1, er, eg, eb, 3.0 / 16.0)
                diffuse(bufR, bufG, bufB, width, height, x, y + 1, er, eg, eb, 5.0 / 16.0)
                diffuse(bufR, bufG, bufB, width, height, x + direction, y + 1, er, eg, eb, 1.0 / 16.0)
                x += direction
            }
        }
    }

    private fun diffuse(
        bufR: DoubleArray,
        bufG: DoubleArray,
        bufB: DoubleArray,
        width: Int,
        height: Int,
        nx: Int,
        ny: Int,
        er: Double,
        eg: Double,
        eb: Double,
        weight: Double,
    ) {
        if (nx in 0 until width && ny in 0 until height) {
            val nIdx = ny * width + nx
            bufR[nIdx] += er * weight
            bufG[nIdx] += eg * weight
            bufB[nIdx] += eb * weight
        }
    }

    private fun quantizeNearest(
        bufR: DoubleArray,
        bufG: DoubleArray,
        bufB: DoubleArray,
        nPx: Int,
        palette: Array<IntArray>,
        indices: IntArray,
    ) {
        for (idx in 0 until nPx) {
            indices[idx] =
                EInkPalette.nearestIndex(
                    palette = palette,
                    r = clampByte(bufR[idx]),
                    g = clampByte(bufG[idx]),
                    b = clampByte(bufB[idx]),
                    weighted = false,
                )
        }
    }
}
