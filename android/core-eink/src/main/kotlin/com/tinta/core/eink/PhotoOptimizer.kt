package com.tinta.core.eink

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-JVM image adjustments and adaptive 6-color E-Ink photo optimizer.
 *
 * Ports both the PIL `ImageEnhance` pipeline (`brightness -> contrast -> saturation`) from
 * `scripts/upload_image.py` and the official app's `cC()` optimizer from
 * `scripts/upload_image_app_algo.py`.
 */
object PhotoOptimizer {
    /**
     * Applies pre-dither adjustments in PIL `ImageEnhance` order:
     * Brightness -> Contrast -> Color (Saturation).
     *
     * Operates on an ARGB `IntArray` and returns a new array without mutating [argb].
     */
    fun applyBasicAdjustments(
        argb: IntArray,
        brightness: Float = 1.0f,
        contrast: Float = 1.0f,
        saturation: Float = 1.0f,
    ): IntArray {
        val out = argb.copyOf()
        if (out.isEmpty()) return out

        // 1. Brightness (blend against solid black)
        if (brightness != 1.0f) {
            val bf = brightness.toDouble()
            for (i in out.indices) {
                val px = out[i]
                val a = (px ushr 24) and 0xFF
                val r = clampByte(argbRed(px) * bf)
                val g = clampByte(argbGreen(px) * bf)
                val b = clampByte(argbBlue(px) * bf)
                out[i] = packArgb(r, g, b, a)
            }
        }

        // 2. Contrast (blend against mean grayscale luminance, matching PIL ImageEnhance.Contrast)
        if (contrast != 1.0f) {
            val cf = contrast.toDouble()
            var lumaSum = 0.0
            for (px in out) {
                lumaSum += 0.299 * argbRed(px) + 0.587 * argbGreen(px) + 0.114 * argbBlue(px)
            }
            val meanLuma = lumaSum / out.size
            for (i in out.indices) {
                val px = out[i]
                val a = (px ushr 24) and 0xFF
                val r = clampByte(meanLuma + (argbRed(px) - meanLuma) * cf)
                val g = clampByte(meanLuma + (argbGreen(px) - meanLuma) * cf)
                val b = clampByte(meanLuma + (argbBlue(px) - meanLuma) * cf)
                out[i] = packArgb(r, g, b, a)
            }
        }

        // 3. Saturation / Color (blend against per-pixel grayscale luminance, matching PIL ImageEnhance.Color)
        if (saturation != 1.0f) {
            val sf = saturation.toDouble()
            for (i in out.indices) {
                val px = out[i]
                val a = (px ushr 24) and 0xFF
                val r0 = argbRed(px)
                val g0 = argbGreen(px)
                val b0 = argbBlue(px)
                val gray = 0.299 * r0 + 0.587 * g0 + 0.114 * b0
                val r = clampByte(gray + (r0 - gray) * sf)
                val g = clampByte(gray + (g0 - gray) * sf)
                val b = clampByte(gray + (b0 - gray) * sf)
                out[i] = packArgb(r, g, b, a)
            }
        }

        return out
    }

    /**
     * Faithful port of `cC(imageData, colorNum = 6)` from `app-service.js` /
     * `scripts/upload_image_app_algo.py`.
     *
     * Performs luminance & chroma histogram analysis, flat-region denoising, separable box-blur
     * luma unsharp masking, shadow/midtone lift, contrast around `p50`, and adaptive saturation
     * while leaving pure primary and black/white pixels untouched so crisp text & graphics stay sharp.
     */
    fun optimizeEInkPhoto6Color(
        argb: IntArray,
        width: Int,
        height: Int,
    ): IntArray {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE && argb.size.toLong() >= total) {
            "Expected at least ${width}x$height ($total) pixels, got ${argb.size}"
        }
        val nPx = total.toInt()

        val stride = max(1, nPx / 20_000)
        val lHist = IntArray(256)
        val cHist = IntArray(256)
        var hiSat = 0
        var midNeutral = 0
        var darkPx = 0
        var samples = 0

        var i = 0
        while (i < nPx) {
            val px = argb[i]
            val r = argbRed(px)
            val g = argbGreen(px)
            val b = argbBlue(px)
            val c = max(r, max(g, b)) - min(r, min(g, b))
            val y = ((77 * r + 150 * g + 29 * b) / 256.0).roundToInt().coerceIn(0, 255)
            lHist[y]++
            cHist[c]++
            if (c > 60) hiSat++
            if (y in 136..229 && c < 40) midNeutral++
            if (y < 85) darkPx++
            samples++
            i += stride
        }

        val v = 1.0 - smoothstep((hiSat.toDouble() / samples - 0.12) / 0.25)
        val p10 = percentile(lHist, samples, 0.10)
        val p50 = percentile(lHist, samples, 0.50)
        val p90 = percentile(lHist, samples, 0.90)
        val c75 = percentile(cHist, samples, 0.75)

        val cAmt = smoothstep((210.0 - p50) / 115.0)
        if (v <= 0.0 && cAmt <= 0.0) {
            return argb.copyOf(nPx)
        }

        val scale6 = 0.8
        val k = cAmt * scale6 * (0.07 + 0.18 * (1.0 - smoothstep((p90 - p10 - 55.0) / 125.0)))
        val xLift = cAmt * scale6 * min(28.0, max(0.0, 0.3 * (220.0 - p90)))
        val tMid = min(22.0, max(0.0, 0.8 * (225.0 - p90))) * smoothstep(midNeutral.toDouble() / samples / 0.35) * v
        val iDark = min(22.0, max(0.0, 0.4 * (75.0 - p10))) * smoothstep(darkPx.toDouble() / samples / 0.30) * v
        val nBlk = min(5.0, max(0.0, 0.4 * (30.0 - p10))) * v
        val bSat = min(0.60, max(0.0, (82.0 - c75) / 80.0)) * v

        val luma = FloatArray(nPx)
        for (idx in 0 until nPx) {
            val px = argb[idx]
            luma[idx] = (77 * argbRed(px) + 150 * argbGreen(px) + 29 * argbBlue(px)) / 256f
        }
        val blurred = boxBlurLuma(luma, width, height)

        val out = IntArray(nPx)
        for (yRow in 0 until height) {
            val rowOffset = yRow * width
            val hasVerticalNeighbors = yRow in 1 until height - 1
            for (xCol in 0 until width) {
                val idx = rowOffset + xCol
                val px = argb[idx]
                val r = argbRed(px)
                val g = argbGreen(px)
                val b = argbBlue(px)
                val a = (px ushr 24) and 0xFF

                // Skip pure primary / BW pixels so crisp text & graphics stay untouched.
                if (isPurePrimaryOrBw(r, g, b)) {
                    out[idx] = px
                    continue
                }

                val yVal = luma[idx].toDouble()
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC
                var u = yVal

                if (hasVerticalNeighbors && xCol in 1 until width - 1) {
                    val l1 = luma[idx - 1].toDouble()
                    val l2 = luma[idx + 1].toDouble()
                    val l3 = luma[idx - width].toDouble()
                    val l4 = luma[idx + width].toDouble()
                    val avg = (l1 + l2 + l3 + l4) / 4.0
                    val diff = yVal - avg
                    val span = max(max(l1, l2), max(l3, l4)) - min(min(l1, l2), min(l3, l4))
                    if (span < 12.0 && abs(diff) < 4.0) {
                        u += 0.3 * (avg - yVal)
                    }
                }

                val detail = yVal - blurred[idx].toDouble()
                u += (0.25 * detail).coerceIn(-5.0, 8.0) * v

                val neutralW = 1.0 - smoothstep((chroma - 12.0) / 48.0)
                val fMid =
                    tMid *
                        smoothstep((yVal - 110.0) / 65.0) *
                        (1.0 - smoothstep((yVal - 215.0) / 40.0)) *
                        neutralW
                val yDark =
                    iDark *
                        smoothstep((yVal - 12.0) / 38.0) *
                        (1.0 - smoothstep((yVal - 85.0) / 65.0))
                val wBlk = nBlk * (1.0 - smoothstep(yVal / 55.0))

                var sVal = (u + fMid + yDark - wBlk).coerceIn(0.0, 255.0)
                if (k > 0.0 || xLift > 0.0) {
                    sVal = (sVal + (sVal - p50) * k + xLift * smoothstep((sVal - 8.0) / 64.0)).coerceIn(0.0, 255.0)
                }

                var satGain =
                    1.0 +
                        bSat *
                        (0.45 + 2.3 * (1.0 - smoothstep((chroma.toDouble() / max(1, maxC) - 0.12) / 0.65))) *
                        smoothstep((chroma - 4.0) / 24.0) *
                        smoothstep((yVal - 12.0) / 38.0) *
                        (1.0 - smoothstep((yVal - 220.0) / 35.0))

                val hiD = maxC - yVal
                val loD = minC - yVal
                if (hiD > 0.0) {
                    satGain = min(satGain, (255.0 - sVal) / hiD)
                }
                if (loD < 0.0) {
                    satGain = min(satGain, sVal / -loD)
                }

                out[idx] =
                    packArgb(
                        r = clampByte(sVal + (r - yVal) * satGain),
                        g = clampByte(sVal + (g - yVal) * satGain),
                        b = clampByte(sVal + (b - yVal) * satGain),
                        a = a,
                    )
            }
        }

        return out
    }

    private fun isPurePrimaryOrBw(
        r: Int,
        g: Int,
        b: Int,
    ): Boolean = (r == 0 || r == 255) && (g == 0 || g == 255) && (b == 0 || b == 255)

    private fun smoothstep(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    private fun percentile(
        hist: IntArray,
        samples: Int,
        q: Double,
    ): Int {
        val target = samples * q
        var acc = 0
        for (idx in hist.indices) {
            acc += hist[idx]
            if (acc >= target) return idx
        }
        return 255
    }

    private fun boxBlurLuma(
        luma: FloatArray,
        width: Int,
        height: Int,
    ): FloatArray {
        val radius = min(width, height).div(100.0).roundToInt().coerceIn(2, 12)
        val tmp = FloatArray(width * height)

        for (y in 0 until height) {
            val row = y * width
            var acc = 0.0
            val initEnd = min(width, radius + 1)
            for (x in 0 until initEnd) {
                acc += luma[row + x]
            }
            for (x in 0 until width) {
                val lo = max(0, x - radius)
                val hi = min(width - 1, x + radius)
                tmp[row + x] = (acc / (hi - lo + 1)).toFloat()
                if (x - radius >= 0) {
                    acc -= luma[row + x - radius]
                }
                if (x + radius + 1 < width) {
                    acc += luma[row + x + radius + 1]
                }
            }
        }

        val out = FloatArray(width * height)
        val col = FloatArray(height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                col[y] = tmp[y * width + x]
            }
            var acc = 0.0
            val initEnd = min(height, radius + 1)
            for (y in 0 until initEnd) {
                acc += col[y]
            }
            for (y in 0 until height) {
                val lo = max(0, y - radius)
                val hi = min(height - 1, y + radius)
                out[y * width + x] = (acc / (hi - lo + 1)).toFloat()
                if (y - radius >= 0) {
                    acc -= col[y - radius]
                }
                if (y + radius + 1 < height) {
                    acc += col[y + radius + 1]
                }
            }
        }

        return out
    }
}
