package com.tinta.core.eink

import com.tinta.core.model.CanvasOverlay
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure JVM ARGB buffer used to composite foreground [ImageLayer] overlays in `:core-eink`
 * without requiring Android `Bitmap` APIs.
 */
class ArgbImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val expected = width.toLong() * height.toLong()
        require(expected <= Int.MAX_VALUE && pixels.size.toLong() == expected) {
            "Expected $expected pixels, got ${pixels.size}"
        }
    }
}

/**
 * Pure JVM foreground overlay renderer and alpha-compositor for [ShapeLayer] and [ImageLayer].
 *
 * Used by both `:feature-studio` (pre-dither compositing & Compare Original) and deterministic
 * `:core-eink` unit tests.
 */
object OverlayRenderer {
    /**
     * Composites a [ShapeLayer] directly onto [targetArgb] (`width x height`) using nearest
     * E-Ink pigments when [simulatePhysical] is `true`, or exact sRGB pigments otherwise.
     */
    fun drawShapeLayer(
        targetArgb: IntArray,
        width: Int,
        height: Int,
        layer: ShapeLayer,
        simulatePhysical: Boolean,
    ) {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE && targetArgb.size.toLong() >= total) {
            "Expected at least $total target pixels, got ${targetArgb.size}"
        }

        val fillColor =
            layer.fillColorHex
                ?.takeIf { it.isNotBlank() }
                ?.let { EInkPalette.mapHexToNearestPigment(it, simulatePhysical) }
        val strokeColor =
            layer.strokeColorHex
                ?.takeIf { it.isNotBlank() }
                ?.let { EInkPalette.mapHexToNearestPigment(it, simulatePhysical) }

        if (fillColor == null && strokeColor == null) return
        if (layer.type == ShapeType.LINE && strokeColor == null) return

        val cx = layer.x * width
        val cy = layer.y * height
        val halfW = (layer.widthNorm * width * 0.5f).coerceAtLeast(1f)
        val halfH = (layer.heightNorm * height * 0.5f).coerceAtLeast(1f)
        val scaleFactor = min(width, height) / EInkPalette.DEFAULT_WIDTH.toFloat()
        val strokePx = (layer.strokeWidthDp * 2.1f * scaleFactor).coerceAtLeast(1f)
        val halfStroke = strokePx * 0.5f

        val cornerRadius = min(halfW, halfH) * 0.36f
        val arrowHeadLen = min(halfW * 0.65f, max(strokePx * 3.2f, 12f * scaleFactor))
        val arrowHeadHalfH = arrowHeadLen * 0.62f

        val rad = Math.toRadians(-layer.rotationDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        // Conservative axis-aligned bounding box in canvas space
        val effHalfH = if (layer.type == ShapeType.ARROW) max(halfH, arrowHeadHalfH) else halfH
        val pad = strokePx + 2f
        val extX = abs(halfW * cosR) + abs(effHalfH * sinR) + pad
        val extY = abs(halfW * sinR) + abs(effHalfH * cosR) + pad
        if (cx + extX < 0f || cx - extX >= width || cy + extY < 0f || cy - extY >= height) return
        val minX = (cx - extX).toInt().coerceIn(0, width - 1)
        val maxX = (cx + extX).roundToInt().coerceIn(0, width - 1)
        val minY = (cy - extY).toInt().coerceIn(0, height - 1)
        val maxY = (cy + extY).roundToInt().coerceIn(0, height - 1)

        for (y in minY..maxY) {
            val rowOffset = y * width
            val dy = y + 0.5f - cy
            for (x in minX..maxX) {
                val dx = x + 0.5f - cx
                val lx = dx * cosR - dy * sinR
                val ly = dx * sinR + dy * cosR

                when (layer.type) {
                    ShapeType.RECTANGLE -> {
                        val insideFill = abs(lx) <= halfW && abs(ly) <= halfH
                        val onStroke = strokeColor != null && abs(boxSdf(lx, ly, halfW, halfH)) <= halfStroke
                        paintFillAndStroke(
                            targetArgb,
                            rowOffset + x,
                            insideFill,
                            onStroke,
                            fillColor,
                            strokeColor,
                        )
                    }

                    ShapeType.ROUNDED_RECT -> {
                        val sdf = roundedBoxSdf(lx, ly, halfW, halfH, cornerRadius)
                        paintFillAndStroke(
                            targetArgb,
                            rowOffset + x,
                            sdf <= 0f,
                            abs(sdf) <= halfStroke,
                            fillColor,
                            strokeColor,
                        )
                    }

                    ShapeType.CIRCLE -> {
                        val sdf = ellipseApproxSdf(lx, ly, halfW, halfH)
                        paintFillAndStroke(
                            targetArgb,
                            rowOffset + x,
                            sdf <= 0f,
                            abs(sdf) <= halfStroke,
                            fillColor,
                            strokeColor,
                        )
                    }

                    ShapeType.TRIANGLE -> {
                        val ax = 0f
                        val ay = -halfH
                        val bx = halfW
                        val by = halfH
                        val cxTri = -halfW
                        val cyTri = halfH
                        val inside = fillColor != null && pointInTriangle(lx, ly, ax, ay, bx, by, cxTri, cyTri)
                        val onStroke =
                            strokeColor != null &&
                                min(
                                    pointToSegmentDistance(lx, ly, ax, ay, bx, by),
                                    min(
                                        pointToSegmentDistance(lx, ly, bx, by, cxTri, cyTri),
                                        pointToSegmentDistance(lx, ly, cxTri, cyTri, ax, ay),
                                    ),
                                ) <= halfStroke
                        paintFillAndStroke(
                            targetArgb,
                            rowOffset + x,
                            inside,
                            onStroke,
                            fillColor,
                            strokeColor,
                        )
                    }

                    ShapeType.LINE -> {
                        if (strokeColor != null) {
                            val d = pointToSegmentDistance(lx, ly, -halfW, 0f, halfW, 0f)
                            if (d <= halfStroke) {
                                targetArgb[rowOffset + x] = strokeColor
                            }
                        }
                    }

                    ShapeType.ARROW -> {
                        val color = strokeColor ?: fillColor
                        if (color != null) {
                            val shaftEnd = (halfW - arrowHeadLen * 0.55f).coerceAtLeast(-halfW)
                            val onShaft = pointToSegmentDistance(lx, ly, -halfW, 0f, shaftEnd, 0f) <= halfStroke
                            val onHead =
                                pointInTriangle(
                                    lx,
                                    ly,
                                    halfW,
                                    0f,
                                    halfW - arrowHeadLen,
                                    -arrowHeadHalfH,
                                    halfW - arrowHeadLen,
                                    arrowHeadHalfH,
                                )
                            if (onShaft || onHead) {
                                targetArgb[rowOffset + x] = color
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Composites a foreground [ImageLayer] onto [targetArgb] (`width x height`), preserving alpha
     * transparency, aspect ratio, and rotation.
     */
    fun drawImageLayer(
        targetArgb: IntArray,
        width: Int,
        height: Int,
        layer: ImageLayer,
        image: ArgbImage,
    ) {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE && targetArgb.size.toLong() >= total) {
            "Expected at least $total target pixels, got ${targetArgb.size}"
        }

        val baseSize = min(width, height) * layer.scale.coerceIn(0.05f, 3f)
        val imgLongEdge = max(image.width, image.height).coerceAtLeast(1).toFloat()
        val drawW = image.width * (baseSize / imgLongEdge)
        val drawH = image.height * (baseSize / imgLongEdge)
        val halfDrawW = drawW * 0.5f
        val halfDrawH = drawH * 0.5f

        val cx = layer.x * width
        val cy = layer.y * height
        val rad = Math.toRadians(-layer.rotationDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        val extX = abs(halfDrawW * cosR) + abs(halfDrawH * sinR) + 1f
        val extY = abs(halfDrawW * sinR) + abs(halfDrawH * cosR) + 1f
        if (cx + extX < 0f || cx - extX >= width || cy + extY < 0f || cy - extY >= height) return
        val minX = (cx - extX).toInt().coerceIn(0, width - 1)
        val maxX = (cx + extX).roundToInt().coerceIn(0, width - 1)
        val minY = (cy - extY).toInt().coerceIn(0, height - 1)
        val maxY = (cy + extY).roundToInt().coerceIn(0, height - 1)

        val invDrawW = image.width / drawW.coerceAtLeast(1f)
        val invDrawH = image.height / drawH.coerceAtLeast(1f)

        for (y in minY..maxY) {
            val rowOffset = y * width
            val dy = y + 0.5f - cy
            for (x in minX..maxX) {
                val dx = x + 0.5f - cx
                val lx = dx * cosR - dy * sinR
                val ly = dx * sinR + dy * cosR

                if (abs(lx) <= halfDrawW && abs(ly) <= halfDrawH) {
                    val sx = ((lx + halfDrawW) * invDrawW).toInt().coerceIn(0, image.width - 1)
                    val sy = ((ly + halfDrawH) * invDrawH).toInt().coerceIn(0, image.height - 1)
                    val src = image.pixels[sy * image.width + sx]
                    val srcA = (src ushr 24) and 0xFF
                    if (srcA == 0) continue
                    val idx = rowOffset + x
                    if (srcA == 255) {
                        targetArgb[idx] = src
                    } else {
                        targetArgb[idx] = alphaBlendOver(src, targetArgb[idx])
                    }
                }
            }
        }
    }

    /**
     * Composites a mixed list of [CanvasOverlay] items in ascending [CanvasOverlay.zIndex] order,
     * delegating [CanvasOverlay.Text] items to [drawText] so callers can supply `StaticLayout` text
     * rendering on Android or a stub in pure JVM tests.
     */
    fun compositeOrderedOverlays(
        targetArgb: IntArray,
        width: Int,
        height: Int,
        overlays: List<CanvasOverlay>,
        imageLookup: (ImageLayer) -> ArgbImage?,
        simulatePhysical: Boolean,
        drawText: (CanvasOverlay.Text) -> Unit = {},
    ) {
        require(width > 0 && height > 0) { "Dimensions must be positive: ${width}x$height" }
        val total = width.toLong() * height.toLong()
        require(total <= Int.MAX_VALUE && targetArgb.size.toLong() >= total) {
            "Expected at least $total target pixels, got ${targetArgb.size}"
        }
        overlays.sortedBy { it.zIndex }.forEach { overlay ->
            when (overlay) {
                is CanvasOverlay.Shape -> {
                    drawShapeLayer(
                        targetArgb = targetArgb,
                        width = width,
                        height = height,
                        layer = overlay.layer,
                        simulatePhysical = simulatePhysical,
                    )
                }

                is CanvasOverlay.Image -> {
                    val img = imageLookup(overlay.layer) ?: return@forEach
                    drawImageLayer(
                        targetArgb = targetArgb,
                        width = width,
                        height = height,
                        layer = overlay.layer,
                        image = img,
                    )
                }

                is CanvasOverlay.Text -> {
                    drawText(overlay)
                }
            }
        }
    }

    /**
     * Porter-Duff `SRC_OVER` alpha blend of [srcArgb] over [dstArgb].
     */
    fun alphaBlendOver(
        srcArgb: Int,
        dstArgb: Int,
    ): Int {
        val sa = ((srcArgb ushr 24) and 0xFF) / 255f
        val invSa = 1f - sa
        val sr = (srcArgb ushr 16) and 0xFF
        val sg = (srcArgb ushr 8) and 0xFF
        val sb = srcArgb and 0xFF
        val da = ((dstArgb ushr 24) and 0xFF) / 255f
        val dr = (dstArgb ushr 16) and 0xFF
        val dg = (dstArgb ushr 8) and 0xFF
        val db = dstArgb and 0xFF

        val outA = sa + da * invSa
        if (outA <= 0f) return 0
        val outR = ((sr * sa + dr * da * invSa) / outA).roundToInt().coerceIn(0, 255)
        val outG = ((sg * sa + dg * da * invSa) / outA).roundToInt().coerceIn(0, 255)
        val outB = ((sb * sa + db * da * invSa) / outA).roundToInt().coerceIn(0, 255)
        val alphaByte = (outA * 255f).roundToInt().coerceIn(0, 255)
        return packArgb(outR, outG, outB, alphaByte)
    }

    private fun paintFillAndStroke(
        targetArgb: IntArray,
        pixelIndex: Int,
        insideFill: Boolean,
        onStroke: Boolean,
        fillColor: Int?,
        strokeColor: Int?,
    ) {
        if (insideFill && fillColor != null) {
            targetArgb[pixelIndex] = fillColor
        }
        if (onStroke && strokeColor != null) {
            targetArgb[pixelIndex] = strokeColor
        }
    }

    private fun boxSdf(
        px: Float,
        py: Float,
        halfW: Float,
        halfH: Float,
    ): Float {
        val qx = abs(px) - halfW
        val qy = abs(py) - halfH
        val ox = max(qx, 0f)
        val oy = max(qy, 0f)
        val outside = sqrt(ox * ox + oy * oy)
        val inside = min(max(qx, qy), 0f)
        return outside + inside
    }

    private fun roundedBoxSdf(
        px: Float,
        py: Float,
        halfW: Float,
        halfH: Float,
        radius: Float,
    ): Float {
        val r = radius.coerceIn(0f, min(halfW, halfH))
        return boxSdf(px, py, halfW - r, halfH - r) - r
    }

    private fun ellipseApproxSdf(
        px: Float,
        py: Float,
        rx: Float,
        ry: Float,
    ): Float {
        val safeRx = rx.coerceAtLeast(1f)
        val safeRy = ry.coerceAtLeast(1f)
        val nx = px / safeRx
        val ny = py / safeRy
        val k0 = sqrt(nx * nx + ny * ny)
        val gx = nx / safeRx
        val gy = ny / safeRy
        val k1 = sqrt(gx * gx + gy * gy)
        return if (k1 > 1e-6f) k0 * (k0 - 1f) / k1 else -min(safeRx, safeRy)
    }

    private fun pointToSegmentDistance(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val lenSq = abx * abx + aby * aby
        if (lenSq <= 0.0001f) {
            val dx = px - ax
            val dy = py - ay
            return sqrt(dx * dx + dy * dy)
        }
        val t = (((px - ax) * abx + (py - ay) * aby) / lenSq).coerceIn(0f, 1f)
        val dx = px - (ax + t * abx)
        val dy = py - (ay + t * aby)
        return sqrt(dx * dx + dy * dy)
    }

    private fun pointInTriangle(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        cx: Float,
        cy: Float,
    ): Boolean {
        val d1 = sign(px, py, ax, ay, bx, by)
        val d2 = sign(px, py, bx, by, cx, cy)
        val d3 = sign(px, py, cx, cy, ax, ay)
        val hasNeg = (d1 < 0f) || (d2 < 0f) || (d3 < 0f)
        val hasPos = (d1 > 0f) || (d2 > 0f) || (d3 > 0f)
        return !(hasNeg && hasPos)
    }

    private fun sign(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
    ): Float = (px - bx) * (ay - by) - (ax - bx) * (py - by)
}
