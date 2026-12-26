package com.tinta.feature.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.tinta.core.eink.ArgbImage
import com.tinta.core.eink.CanvasBackgroundRenderer
import com.tinta.core.eink.ColumnMajorPacker
import com.tinta.core.eink.EInkDitherer
import com.tinta.core.eink.EInkPalette
import com.tinta.core.eink.OverlayRenderer
import com.tinta.core.eink.PhotoOptimizer
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.CanvasOverlay
import com.tinta.core.model.CropTransform
import com.tinta.core.model.ImageAdjustments
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.PaletteType
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextLayer

/**
 * Output of the E-Ink rendering pipeline used for both Studio preview and BLE upload packing.
 *
 * [backgroundOnlyBitmap] and [textOverlayBitmap] allow live photo pan/zoom gestures to move only
 * the background layer while keeping all text overlays pinned stationary.
 */
data class RenderedEInkResult(
    val previewBitmap: Bitmap,
    val originalCroppedBitmap: Bitmap,
    val indices: IntArray,
    val backgroundOnlyBitmap: Bitmap = previewBitmap,
    val textOverlayBitmap: Bitmap? = null,
) {
    fun packForHardware(
        width: Int,
        height: Int,
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ): ByteArray = ColumnMajorPacker.pack4bppWithOrientation(indices, width, height, orientation)

    /**
     * Safely recycles all distinct non-recycled bitmaps owned by this render result.
     */
    fun recycle() {
        val seen = linkedSetOf<Bitmap>()
        seen.add(previewBitmap)
        seen.add(originalCroppedBitmap)
        seen.add(backgroundOnlyBitmap)
        textOverlayBitmap?.let { seen.add(it) }
        seen.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}

/**
 * Renders a photo or signboard [CanvasBackground] with crop transform, `:core-eink` adjustments &
 * dithering, and composites crisp [TextLayer]s using exact hardware palette inks.
 */
object EInkPreviewRenderer {
    fun render(
        context: Context,
        source: Bitmap?,
        transform: CropTransform,
        adjustments: ImageAdjustments,
        textLayers: List<TextLayer>,
        background: CanvasBackground = CanvasBackground.Photo,
        imageLayers: List<ImageLayer> = emptyList(),
        shapeLayers: List<ShapeLayer> = emptyList(),
        overlayBitmaps: Map<String, Bitmap> = emptyMap(),
        targetWidth: Int = EInkPalette.DEFAULT_WIDTH,
        targetHeight: Int = EInkPalette.DEFAULT_HEIGHT,
        previewScaleDivisor: Int = 1,
        includeGestureLayers: Boolean = true,
    ): RenderedEInkResult {
        val w = (targetWidth / previewScaleDivisor.coerceAtLeast(1)).coerceAtLeast(64)
        val h = (targetHeight / previewScaleDivisor.coerceAtLeast(1)).coerceAtLeast(64)

        val cropped = createBitmap(w, h)
        when (background) {
            CanvasBackground.Photo -> {
                val cropCanvas = Canvas(cropped)
                cropCanvas.drawColor(Color.WHITE)
                if (source != null) {
                    drawTransformedSource(cropCanvas, source, transform, w, h)
                }
            }

            is CanvasBackground.Solid,
            is CanvasBackground.Gradient,
            -> {
                val bgArgb = CanvasBackgroundRenderer.renderBackgroundArgb(w, h, background)
                cropped.setPixels(bgArgb, 0, w, 0, 0, w, h)
            }
        }

        val argb = IntArray(w * h)
        cropped.getPixels(argb, 0, w, 0, 0, w, h)

        val hasManualTune =
            adjustments.brightness != 1.0f ||
                adjustments.contrast != 1.0f ||
                adjustments.saturation != 1.0f
        val adjusted =
            if (adjustments.useAppOptimizer) {
                val optimized = PhotoOptimizer.optimizeEInkPhoto6Color(argb, w, h)
                if (hasManualTune) {
                    PhotoOptimizer.applyBasicAdjustments(
                        argb = optimized,
                        brightness = adjustments.brightness,
                        contrast = adjustments.contrast,
                        saturation = adjustments.saturation,
                    )
                } else {
                    optimized
                }
            } else {
                PhotoOptimizer.applyBasicAdjustments(
                    argb = argb,
                    brightness = adjustments.brightness,
                    contrast = adjustments.contrast,
                    saturation = adjustments.saturation,
                )
            }

        // Solid and gradient signboards are authored in exact sRGB [0..255], so quantize them
        // against SRGB_RGB (never duller CALIBRATED_RGB, which turns purple/magenta whitish-red).
        val palette =
            if (background is CanvasBackground.Photo) {
                EInkPalette.paletteFor(adjustments.palette)
            } else {
                EInkPalette.SRGB_RGB
            }
        val displayPalette =
            if (adjustments.simulatePhysicalEInk) EInkPalette.CALIBRATED_RGB else EInkPalette.SRGB_RGB

        val useCalibratedText =
            background is CanvasBackground.Photo && adjustments.palette == PaletteType.CALIBRATED
        val orderedOverlays =
            buildList {
                shapeLayers.forEach { add(CanvasOverlay.Shape(it)) }
                imageLayers.forEach { add(CanvasOverlay.Image(it)) }
                textLayers.forEach { add(CanvasOverlay.Text(it)) }
            }.sortedBy { it.zIndex }
        val hasOverlays = orderedOverlays.isNotEmpty()

        val argbImageCache =
            if (imageLayers.isNotEmpty()) {
                buildMap {
                    imageLayers.forEach { imgLayer ->
                        val bmp = overlayBitmaps[imgLayer.assetFileName] ?: return@forEach
                        put(imgLayer.assetFileName, bitmapToArgbImage(bmp))
                    }
                }
            } else {
                emptyMap()
            }

        // Render background-only dithered bitmap so live pan/zoom gestures never drag foreground overlays.
        val backgroundOnlyBitmap =
            if (includeGestureLayers && hasOverlays && background is CanvasBackground.Photo) {
                val bgIndices = EInkDitherer.quantize(adjusted, w, h, palette, adjustments.dither)
                val bgPreviewArgb = EInkDitherer.indicesToArgb(bgIndices, displayPalette)
                createBitmap(w, h).also { it.setPixels(bgPreviewArgb, 0, w, 0, 0, w, h) }
            } else {
                null
            }

        // Transparent stationary overlay bitmap containing all foreground overlays (for active gestures).
        val textOverlayBitmap =
            if (includeGestureLayers && hasOverlays) {
                renderOverlaysBitmap(
                    context = context,
                    orderedOverlays = orderedOverlays,
                    argbImageCache = argbImageCache,
                    width = w,
                    height = h,
                    simulatePhysical = useCalibratedText,
                )
            } else {
                null
            }

        // Composite shapes, image overlays, and text/emoji layers onto the full-color adjusted image
        // BEFORE dithering, so emojis/photos dither naturally while exact palette inks stay crisp.
        val compositeArgb =
            if (hasOverlays) {
                val compositePixels = adjusted.copyOf()
                val originalArgb = if (includeGestureLayers) IntArray(w * h) else null
                if (originalArgb != null) {
                    cropped.getPixels(originalArgb, 0, w, 0, 0, w, h)
                }
                val originalCanvas = if (includeGestureLayers) Canvas(cropped) else null
                var compositeBitmap: Bitmap? = null
                var compositeCanvas: Canvas? = null
                var compositePixelsDirty = false
                var originalPixelsDirty = false

                fun flushToBitmaps() {
                    if (compositePixelsDirty) {
                        val bmp = compositeBitmap ?: createBitmap(w, h).also { compositeBitmap = it }
                        bmp.setPixels(compositePixels, 0, w, 0, 0, w, h)
                        if (compositeCanvas == null) compositeCanvas = Canvas(bmp)
                        compositePixelsDirty = false
                    }
                    if (originalPixelsDirty && originalArgb != null) {
                        cropped.setPixels(originalArgb, 0, w, 0, 0, w, h)
                        originalPixelsDirty = false
                    }
                }

                orderedOverlays.forEach { overlay ->
                    when (overlay) {
                        is CanvasOverlay.Shape -> {
                            if (originalArgb != null) {
                                OverlayRenderer.drawShapeLayer(
                                    originalArgb,
                                    w,
                                    h,
                                    overlay.layer,
                                    simulatePhysical = false,
                                )
                                originalPixelsDirty = true
                            }
                            OverlayRenderer.drawShapeLayer(compositePixels, w, h, overlay.layer, useCalibratedText)
                            compositePixelsDirty = true
                        }

                        is CanvasOverlay.Image -> {
                            val argbImg = argbImageCache[overlay.layer.assetFileName] ?: return@forEach
                            if (originalArgb != null) {
                                OverlayRenderer.drawImageLayer(originalArgb, w, h, overlay.layer, argbImg)
                                originalPixelsDirty = true
                            }
                            OverlayRenderer.drawImageLayer(compositePixels, w, h, overlay.layer, argbImg)
                            compositePixelsDirty = true
                        }

                        is CanvasOverlay.Text -> {
                            if (compositeBitmap == null) {
                                compositeBitmap =
                                    createBitmap(w, h).also {
                                        it.setPixels(compositePixels, 0, w, 0, 0, w, h)
                                        compositeCanvas = Canvas(it)
                                    }
                                compositePixelsDirty = false
                            } else {
                                flushToBitmaps()
                            }
                            if (originalCanvas != null) {
                                drawTextLayer(
                                    context = context,
                                    canvas = originalCanvas,
                                    layer = overlay.layer,
                                    width = w,
                                    height = h,
                                    simulatePhysical = false,
                                )
                                originalArgb?.let { cropped.getPixels(it, 0, w, 0, 0, w, h) }
                            }
                            compositeCanvas?.let { c ->
                                drawTextLayer(
                                    context = context,
                                    canvas = c,
                                    layer = overlay.layer,
                                    width = w,
                                    height = h,
                                    simulatePhysical = useCalibratedText,
                                )
                                compositeBitmap?.getPixels(compositePixels, 0, w, 0, 0, w, h)
                            }
                        }
                    }
                }
                if (originalPixelsDirty && originalArgb != null) {
                    cropped.setPixels(originalArgb, 0, w, 0, 0, w, h)
                }
                compositeBitmap?.recycle()
                compositePixels
            } else {
                adjusted
            }

        val indices = EInkDitherer.quantize(compositeArgb, w, h, palette, adjustments.dither)
        val previewArgb = EInkDitherer.indicesToArgb(indices, displayPalette)

        val previewBitmap = createBitmap(w, h)
        previewBitmap.setPixels(previewArgb, 0, w, 0, 0, w, h)

        return RenderedEInkResult(
            previewBitmap = previewBitmap,
            originalCroppedBitmap = cropped,
            indices = indices,
            backgroundOnlyBitmap = backgroundOnlyBitmap ?: previewBitmap,
            textOverlayBitmap = textOverlayBitmap,
        )
    }

    /**
     * Renders only [orderedOverlays] onto a transparent bitmap at `width x height`.
     */
    private fun renderOverlaysBitmap(
        context: Context,
        orderedOverlays: List<CanvasOverlay>,
        argbImageCache: Map<String, ArgbImage>,
        width: Int,
        height: Int,
        simulatePhysical: Boolean,
    ): Bitmap {
        val overlay = createBitmap(width, height)
        val canvas = Canvas(overlay)
        val pixels = IntArray(width * height)
        orderedOverlays.forEach { item ->
            when (item) {
                is CanvasOverlay.Shape -> {
                    overlay.getPixels(pixels, 0, width, 0, 0, width, height)
                    OverlayRenderer.drawShapeLayer(pixels, width, height, item.layer, simulatePhysical)
                    overlay.setPixels(pixels, 0, width, 0, 0, width, height)
                }

                is CanvasOverlay.Image -> {
                    val img = argbImageCache[item.layer.assetFileName] ?: return@forEach
                    overlay.getPixels(pixels, 0, width, 0, 0, width, height)
                    OverlayRenderer.drawImageLayer(pixels, width, height, item.layer, img)
                    overlay.setPixels(pixels, 0, width, 0, 0, width, height)
                }

                is CanvasOverlay.Text -> {
                    drawTextLayer(
                        context = context,
                        canvas = canvas,
                        layer = item.layer,
                        width = width,
                        height = height,
                        simulatePhysical = simulatePhysical,
                    )
                }
            }
        }
        return overlay
    }

    private fun bitmapToArgbImage(bitmap: Bitmap): ArgbImage {
        val argbBitmap =
            if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
        val pixels = IntArray(argbBitmap.width * argbBitmap.height)
        argbBitmap.getPixels(pixels, 0, argbBitmap.width, 0, 0, argbBitmap.width, argbBitmap.height)
        if (argbBitmap !== bitmap) {
            argbBitmap.recycle()
        }
        return ArgbImage(width = bitmap.width, height = bitmap.height, pixels = pixels)
    }

    private fun drawTransformedSource(
        canvas: Canvas,
        source: Bitmap,
        transform: CropTransform,
        targetWidth: Int,
        targetHeight: Int,
    ) {
        val matrix = Matrix()
        val srcCenterX = source.width / 2f
        val srcCenterY = source.height / 2f
        val rot = ((transform.rotationDegrees % 360) + 360) % 360
        val effectiveSrcW = if (rot == 90 || rot == 270) source.height.toFloat() else source.width.toFloat()
        val effectiveSrcH = if (rot == 90 || rot == 270) source.width.toFloat() else source.height.toFloat()

        val coverScale = maxOf(targetWidth / effectiveSrcW, targetHeight / effectiveSrcH)
        val totalScale = coverScale * transform.scale.coerceIn(MIN_CROP_SCALE, MAX_CROP_SCALE)

        matrix.postTranslate(-srcCenterX, -srcCenterY)
        matrix.postRotate(rot.toFloat())
        matrix.postScale(totalScale, totalScale)
        matrix.postTranslate(
            targetWidth / 2f + transform.offsetX * targetWidth,
            targetHeight / 2f + transform.offsetY * targetHeight,
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
    }

    private fun drawTextLayer(
        context: Context,
        canvas: Canvas,
        layer: TextLayer,
        width: Int,
        height: Int,
        simulatePhysical: Boolean,
    ) {
        if (layer.text.isEmpty()) return
        val typeface = EInkFonts.androidTypeface(context, layer.font)
        val fillColor = EInkPalette.mapHexToNearestPigment(layer.colorHex, simulatePhysical)
        val isDarkFill = Color.red(fillColor) + Color.green(fillColor) + Color.blue(fillColor) < 280
        val contrastColor =
            if (isDarkFill) {
                EInkPalette.argbOf(if (simulatePhysical) EInkPalette.CALIBRATED_RGB else EInkPalette.SRGB_RGB, 1)
            } else {
                EInkPalette.argbOf(if (simulatePhysical) EInkPalette.CALIBRATED_RGB else EInkPalette.SRGB_RGB, 0)
            }

        val scaleFactor = minOf(width, height) / EInkPalette.DEFAULT_WIDTH.toFloat()
        val textSizePx = layer.sizeSp * 2.1f * scaleFactor
        val maxTextWidth = (width * 0.9f).toInt().coerceAtLeast(32)

        val textPaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                this.textSize = textSizePx
                this.color = fillColor
                this.style = Paint.Style.FILL
            }

        val layout =
            StaticLayout.Builder
                .obtain(layer.text, 0, layer.text.length, textPaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build()

        canvas.withTranslation(layer.x * width, layer.y * height) {
            rotate(layer.rotationDeg)
            translate(-layout.width / 2f, -layout.height / 2f)

            when (layer.style) {
                TextBoxStyle.OUTLINE -> {
                    val strokeColor =
                        layer.outlineColorHex
                            ?.takeIf { it.isNotBlank() }
                            ?.let { EInkPalette.mapHexToNearestPigment(it, simulatePhysical) }
                            ?: contrastColor
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeWidth = (textSizePx * 0.14f).coerceAtLeast(3f)
                    textPaint.strokeJoin = Paint.Join.ROUND
                    textPaint.color = strokeColor
                    layout.draw(this)
                    textPaint.style = Paint.Style.FILL
                    textPaint.color = fillColor
                    layout.draw(this)
                }

                TextBoxStyle.PILL -> {
                    val padX = textSizePx * 0.35f
                    val padY = textSizePx * 0.2f
                    val pillColor =
                        layer.pillColorHex
                            ?.takeIf { it.isNotBlank() }
                            ?.let { EInkPalette.mapHexToNearestPigment(it, simulatePhysical) }
                            ?: contrastColor
                    val bgPaint =
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = pillColor
                            style = Paint.Style.FILL
                        }
                    val maxLineWidth = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f
                    val centerX = layout.width / 2f
                    val rect =
                        RectF(
                            centerX - maxLineWidth / 2f - padX,
                            -padY,
                            centerX + maxLineWidth / 2f + padX,
                            layout.height + padY,
                        )
                    drawRoundRect(rect, textSizePx * 0.3f, textSizePx * 0.3f, bgPaint)
                    layout.draw(this)
                }

                TextBoxStyle.PLAIN -> {
                    layout.draw(this)
                }
            }
        }
    }
}
