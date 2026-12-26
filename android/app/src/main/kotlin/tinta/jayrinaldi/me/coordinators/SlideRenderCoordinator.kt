package tinta.jayrinaldi.me.coordinators

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.feature.studio.EInkPreviewRenderer
import com.tinta.feature.studio.RenderedEInkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Unifies E-Ink preview rendering, disk-backed slide decoding, and thumbnail generation so
 * Studio, Slideshow, Fullscreen, and Upload flows share a single rendering path.
 */
object SlideRenderCoordinator {
    const val THUMBNAIL_SHORT_EDGE_PX: Int = 276

    fun writeThumbnailFile(
        bitmap: Bitmap,
        dest: File,
    ) {
        runCatching {
            dest.parentFile?.mkdirs()
            val shortEdge = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val scaled =
                if (shortEdge <= THUMBNAIL_SHORT_EDGE_PX) {
                    bitmap
                } else {
                    val scale = THUMBNAIL_SHORT_EDGE_PX.toFloat() / shortEdge
                    val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                    bitmap.scale(targetW, targetH, filter = false)
                }
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    suspend fun renderSlideFromDisk(
        context: Context,
        slidesDir: File,
        slide: SlideItem,
        spec: TargetDeviceSpec,
        orientation: ProjectOrientation,
        previewScaleDivisor: Int = 1,
        includeGestureLayers: Boolean = false,
    ): RenderedEInkResult? =
        withContext(Dispatchers.Default) {
            val source =
                if (slide.usesPhotoBackground) {
                    val srcFile = File(slidesDir, slide.sourceFile)
                    if (!srcFile.isFile) return@withContext null
                    BitmapFactory.decodeFile(srcFile.absolutePath) ?: return@withContext null
                } else {
                    null
                }
            val slideOverlays =
                buildMap<String, Bitmap> {
                    slide.imageLayers.forEach { img ->
                        val file = File(slidesDir, img.assetFileName)
                        if (file.isFile) {
                            val decoded = BitmapFactory.decodeFile(file.absolutePath)
                            if (decoded != null) put(img.assetFileName, decoded)
                        }
                    }
                }
            try {
                EInkPreviewRenderer.render(
                    context = context,
                    source = source,
                    transform = slide.transform,
                    adjustments = slide.adjustments,
                    textLayers = slide.textLayers,
                    background = slide.effectiveBackground,
                    imageLayers = slide.imageLayers,
                    shapeLayers = slide.shapeLayers,
                    overlayBitmaps = slideOverlays,
                    targetWidth = spec.logicalWidth(orientation),
                    targetHeight = spec.logicalHeight(orientation),
                    previewScaleDivisor = previewScaleDivisor,
                    includeGestureLayers = includeGestureLayers,
                )
            } finally {
                slideOverlays.values.forEach { it.recycle() }
                source?.recycle()
            }
        }
}
