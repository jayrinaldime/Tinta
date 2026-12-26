package com.tinta.core.storage

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Normalized EXIF orientation transform (clockwise rotation + optional mirror flip).
 */
data class ExifTransform(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
) {
    val isIdentity: Boolean
        get() = rotationDegrees == 0 && !flipHorizontal && !flipVertical

    val swapsAxes: Boolean
        get() = rotationDegrees == 90 || rotationDegrees == 270
}

/**
 * Pure JVM math helpers for downsampling and normalizing picked/shared images.
 */
object ImageDownsampleMath {
    const val DEFAULT_MAX_LONG_EDGE_PX: Int = 2048
    const val DEFAULT_JPEG_QUALITY: Int = 92

    /**
     * Computes target `(width, height)` preserving aspect ratio with the long edge capped at
     * [maxLongEdgePx]. Images already within the cap keep their original dimensions.
     */
    fun computeTargetDimensions(
        width: Int,
        height: Int,
        maxLongEdgePx: Int = DEFAULT_MAX_LONG_EDGE_PX,
    ): Pair<Int, Int> {
        require(width > 0 && height > 0) { "Image dimensions must be positive: ${width}x$height" }
        require(maxLongEdgePx > 0) { "maxLongEdgePx must be positive: $maxLongEdgePx" }

        val longEdge = max(width, height)
        if (longEdge <= maxLongEdgePx) {
            return width to height
        }
        val scale = maxLongEdgePx.toFloat() / longEdge.toFloat()
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return targetWidth to targetHeight
    }

    /**
     * Calculates a power-of-two [BitmapFactory.Options.inSampleSize] so decoded pixels stay near
     * or above [maxLongEdgePx] without exhausting memory on large camera photos.
     */
    fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxLongEdgePx: Int = DEFAULT_MAX_LONG_EDGE_PX,
    ): Int {
        require(maxLongEdgePx > 0) { "maxLongEdgePx must be positive: $maxLongEdgePx" }
        val longEdge = max(width, height)
        if (longEdge <= maxLongEdgePx) return 1
        var inSampleSize = 1
        while (inSampleSize <= Int.MAX_VALUE / 2 && longEdge / (inSampleSize * 2) >= maxLongEdgePx) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /**
     * Maps an [ExifInterface] orientation constant to clockwise rotation degrees.
     */
    fun exifOrientationDegrees(exifOrientation: Int): Int = exifTransform(exifOrientation).rotationDegrees

    /**
     * Maps all 8 [ExifInterface] orientation constants (including mirror/flip tags used by
     * front-facing cameras) to an [ExifTransform].
     */
    fun exifTransform(exifOrientation: Int): ExifTransform =
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(rotationDegrees = 90)
            ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(rotationDegrees = 180)
            ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(rotationDegrees = 270)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(flipHorizontal = true)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(flipVertical = true)
            ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(rotationDegrees = 90, flipHorizontal = true)
            ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(rotationDegrees = 270, flipHorizontal = true)
            else -> ExifTransform()
        }
}

/**
 * Result metadata returned after copying and normalizing an image into project storage.
 */
data class CopiedImage(
    val width: Int,
    val height: Int,
    val file: File,
)

/**
 * Copies picked or shared `content://` image URIs into app-private project storage, normalizing
 * EXIF orientation and downsampling large photos to a maximum long edge of `2048 px` (JPEG ~92%).
 */
class ImageCopier(
    private val contentResolver: ContentResolver,
    private val fileStore: AtomicFileStore = AtomicFileStore(),
    private val maxLongEdgePx: Int = ImageDownsampleMath.DEFAULT_MAX_LONG_EDGE_PX,
    private val jpegQuality: Int = ImageDownsampleMath.DEFAULT_JPEG_QUALITY,
) {
    init {
        require(maxLongEdgePx > 0) { "maxLongEdgePx must be positive: $maxLongEdgePx" }
        require(jpegQuality in 0..100) { "jpegQuality must be in 0..100: $jpegQuality" }
    }

    /**
     * Decodes [uri], normalizes orientation, caps the long edge to [maxLongEdgePx], and atomically
     * writes the resulting JPEG to [destinationFile].
     */
    fun copyFromUri(
        uri: Uri,
        destinationFile: File,
    ): CopiedImage =
        copyAndEncode(
            uri = uri,
            destinationFile = destinationFile,
            maxEdgePx = maxLongEdgePx,
            format = Bitmap.CompressFormat.JPEG,
            quality = jpegQuality,
        )

    /**
     * Decodes [uri], normalizes orientation, caps the long edge to [maxOverlayLongEdgePx], and
     * atomically writes the resulting PNG to [destinationFile] while preserving alpha transparency
     * (ideal for logos, QR codes, and stickers).
     */
    fun copyOverlayPngFromUri(
        uri: Uri,
        destinationFile: File,
        maxOverlayLongEdgePx: Int = DEFAULT_OVERLAY_MAX_LONG_EDGE_PX,
    ): CopiedImage =
        copyAndEncode(
            uri = uri,
            destinationFile = destinationFile,
            maxEdgePx = maxOverlayLongEdgePx,
            format = Bitmap.CompressFormat.PNG,
            quality = 100,
        )

    private fun copyAndEncode(
        uri: Uri,
        destinationFile: File,
        maxEdgePx: Int,
        format: Bitmap.CompressFormat,
        quality: Int,
    ): CopiedImage {
        val exifTransform = readExifTransform(uri)
        val bounds = decodeBounds(uri)
        val sampleSize =
            ImageDownsampleMath.calculateInSampleSize(
                width = bounds.first,
                height = bounds.second,
                maxLongEdgePx = maxEdgePx,
            )

        val decoded = decodeSampledBitmap(uri, sampleSize)
        var transformed: Bitmap? = null
        try {
            transformed = transformBitmap(decoded, exifTransform, maxEdgePx)
            val bitmapToWrite = transformed
            fileStore.write(destinationFile) { output ->
                check(bitmapToWrite.compress(format, quality, output)) {
                    "Failed to encode image as $format: $destinationFile"
                }
            }
            return CopiedImage(
                width = bitmapToWrite.width,
                height = bitmapToWrite.height,
                file = destinationFile,
            )
        } finally {
            if (transformed != null && transformed !== decoded) {
                transformed.recycle()
            }
            decoded.recycle()
        }
    }

    private fun readExifTransform(uri: Uri): ExifTransform =
        runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val orientation =
                    exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                ImageDownsampleMath.exifTransform(orientation)
            } ?: ExifTransform()
        }.getOrDefault(ExifTransform())

    private fun decodeBounds(uri: Uri): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream =
            contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Unable to open image stream: $uri")
        stream.use {
            BitmapFactory.decodeStream(it, null, options)
        }
        check(options.outWidth > 0 && options.outHeight > 0) {
            "Unable to decode image dimensions: $uri"
        }
        return options.outWidth to options.outHeight
    }

    private fun decodeSampledBitmap(
        uri: Uri,
        inSampleSize: Int,
    ): Bitmap {
        val options =
            BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val stream =
            contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Unable to open image stream: $uri")
        return stream.use {
            BitmapFactory.decodeStream(it, null, options)
                ?: throw IllegalStateException("Unable to decode image bitmap: $uri")
        }
    }

    private fun transformBitmap(
        source: Bitmap,
        exifTransform: ExifTransform,
        maxEdgePx: Int,
    ): Bitmap {
        val rotatedWidth = if (exifTransform.swapsAxes) source.height else source.width
        val rotatedHeight = if (exifTransform.swapsAxes) source.width else source.height
        val (targetWidth, targetHeight) =
            ImageDownsampleMath.computeTargetDimensions(
                width = rotatedWidth,
                height = rotatedHeight,
                maxLongEdgePx = maxEdgePx,
            )

        val needsScale = targetWidth != rotatedWidth || targetHeight != rotatedHeight
        if (exifTransform.isIdentity && !needsScale) {
            return source
        }

        val matrix = Matrix()
        if (exifTransform.flipHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        if (exifTransform.flipVertical) {
            matrix.postScale(1f, -1f)
        }
        if (exifTransform.rotationDegrees != 0) {
            matrix.postRotate(exifTransform.rotationDegrees.toFloat())
        }
        if (needsScale) {
            val scaleX = targetWidth.toFloat() / rotatedWidth.toFloat()
            val scaleY = targetHeight.toFloat() / rotatedHeight.toFloat()
            matrix.postScale(scaleX, scaleY)
        }

        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    companion object {
        const val DEFAULT_OVERLAY_MAX_LONG_EDGE_PX: Int = 1024
    }
}
