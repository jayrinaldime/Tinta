package com.tinta.core.storage

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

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
        val longEdge = max(width, height)
        var inSampleSize = 1
        while (longEdge / (inSampleSize * 2) >= maxLongEdgePx) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /**
     * Maps an [ExifInterface] orientation constant to clockwise rotation degrees.
     */
    fun exifOrientationDegrees(exifOrientation: Int): Int =
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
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
    /**
     * Decodes [uri], normalizes orientation, caps the long edge to [maxLongEdgePx], and atomically
     * writes the resulting JPEG to [destinationFile].
     */
    fun copyFromUri(
        uri: Uri,
        destinationFile: File,
    ): CopiedImage {
        val rotationDegrees = readExifRotation(uri)
        val bounds = decodeBounds(uri)
        val sampleSize =
            ImageDownsampleMath.calculateInSampleSize(
                width = bounds.first,
                height = bounds.second,
                maxLongEdgePx = maxLongEdgePx,
            )

        val decoded = decodeSampledBitmap(uri, sampleSize)
        val transformed = transformBitmap(decoded, rotationDegrees)

        try {
            val bytes =
                ByteArrayOutputStream().use { stream ->
                    check(transformed.compress(Bitmap.CompressFormat.JPEG, jpegQuality, stream)) {
                        "Failed to encode image as JPEG: $destinationFile"
                    }
                    stream.toByteArray()
                }
            fileStore.writeBytes(destinationFile, bytes)
            return CopiedImage(
                width = transformed.width,
                height = transformed.height,
                file = destinationFile,
            )
        } finally {
            if (transformed !== decoded) {
                decoded.recycle()
            }
            transformed.recycle()
        }
    }

    /**
     * Decodes [uri], normalizes orientation, caps the long edge to [maxLongEdgePx], and atomically
     * writes the resulting PNG to [destinationFile] while preserving alpha transparency (ideal for
     * logos, QR codes, and stickers).
     */
    fun copyOverlayPngFromUri(
        uri: Uri,
        destinationFile: File,
        maxOverlayLongEdgePx: Int = DEFAULT_OVERLAY_MAX_LONG_EDGE_PX,
    ): CopiedImage {
        val rotationDegrees = readExifRotation(uri)
        val bounds = decodeBounds(uri)
        val sampleSize =
            ImageDownsampleMath.calculateInSampleSize(
                width = bounds.first,
                height = bounds.second,
                maxLongEdgePx = maxOverlayLongEdgePx,
            )

        val decoded = decodeSampledBitmap(uri, sampleSize)
        val transformed = transformBitmap(decoded, rotationDegrees, maxOverlayLongEdgePx)

        try {
            val bytes =
                ByteArrayOutputStream().use { stream ->
                    check(transformed.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "Failed to encode overlay image as PNG: $destinationFile"
                    }
                    stream.toByteArray()
                }
            fileStore.writeBytes(destinationFile, bytes)
            return CopiedImage(
                width = transformed.width,
                height = transformed.height,
                file = destinationFile,
            )
        } finally {
            if (transformed !== decoded) {
                decoded.recycle()
            }
            transformed.recycle()
        }
    }

    private fun readExifRotation(uri: Uri): Int =
        runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val orientation =
                    exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                ImageDownsampleMath.exifOrientationDegrees(orientation)
            } ?: 0
        }.getOrDefault(0)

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
        rotationDegrees: Int,
        maxEdgePx: Int = maxLongEdgePx,
    ): Bitmap {
        val rotatedWidth = if (rotationDegrees == 90 || rotationDegrees == 270) source.height else source.width
        val rotatedHeight = if (rotationDegrees == 90 || rotationDegrees == 270) source.width else source.height
        val (targetWidth, targetHeight) =
            ImageDownsampleMath.computeTargetDimensions(
                width = rotatedWidth,
                height = rotatedHeight,
                maxLongEdgePx = maxEdgePx,
            )

        val needsRotate = rotationDegrees != 0
        val needsScale = targetWidth != rotatedWidth || targetHeight != rotatedHeight
        if (!needsRotate && !needsScale) {
            return source
        }

        val matrix = Matrix()
        if (needsRotate) {
            matrix.postRotate(rotationDegrees.toFloat())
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
