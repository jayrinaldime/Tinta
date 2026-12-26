package tinta.jayrinaldi.me.coordinators

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import com.tinta.core.ble.UploadPayload
import com.tinta.core.ble.service.BleUploadRequest
import com.tinta.core.ble.service.BleUploadService
import com.tinta.core.eink.ColumnMajorPacker
import com.tinta.core.eink.EInkDitherer
import com.tinta.core.eink.EInkPalette
import com.tinta.core.eink.TestCardGenerator
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.activeSlidesForUpload
import com.tinta.feature.studio.EInkPreviewRenderer
import com.tinta.feature.studio.RenderedEInkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tinta.jayrinaldi.me.MainActivity
import java.io.File
import android.graphics.Color as AndroidColor

enum class UploadMode {
    SINGLE_STUDIO,
    SLIDESHOW_QUEUE,
    PLAY_STORED_SLIDESHOW,
    COLOR_TEST_CARD,
    CLEAR_DISPLAY,
}

/**
 * Builds hardware-packed [UploadPayload]s and launches [BleUploadService] for all 5 upload modes.
 */
object UploadOrchestrator {
    suspend fun generateTestCardPreview(spec: TargetDeviceSpec): Bitmap =
        withContext(Dispatchers.Default) {
            val argb = TestCardGenerator.generateArgb(spec.width, spec.height, label = "TINTA")
            Bitmap.createBitmap(argb, spec.width, spec.height, Bitmap.Config.ARGB_8888)
        }

    fun generateClearDisplayPreview(spec: TargetDeviceSpec): Bitmap =
        Bitmap.createBitmap(
            IntArray(spec.width * spec.height) { AndroidColor.WHITE },
            spec.width,
            spec.height,
            Bitmap.Config.ARGB_8888,
        )

    suspend fun buildPayload(
        context: Context,
        mode: UploadMode,
        targetDisplay: DisplayProfile,
        studioSlide: SlideItem?,
        studioOrientation: ProjectOrientation,
        sourceBitmap: Bitmap?,
        renderedResult: RenderedEInkResult?,
        overlayBitmaps: Map<String, Bitmap>,
        slideshowSlides: List<SlideItem>,
        slideshowOrientation: ProjectOrientation,
        slideshowIntervalSec: Int,
        activeSlidesDir: File,
    ): UploadPayload? {
        val spec = targetDisplay.spec
        val studioBaseOrientation = studioSlide?.effectiveOrientation(studioOrientation) ?: studioOrientation
        val studioUploadOrientation = targetDisplay.preferredUploadOrientation(studioBaseOrientation)

        return withContext(Dispatchers.Default) {
            when (mode) {
                UploadMode.SINGLE_STUDIO -> {
                    val expectedPixels = spec.width * spec.height
                    if (renderedResult != null && renderedResult.indices.size == expectedPixels) {
                        UploadPayload.SingleImage(
                            renderedResult.packForHardware(spec.width, spec.height, studioUploadOrientation),
                        )
                    } else {
                        val slide = studioSlide ?: return@withContext null
                        if (sourceBitmap == null && slide.usesPhotoBackground) return@withContext null
                        val full =
                            EInkPreviewRenderer.render(
                                context = context,
                                source = sourceBitmap,
                                transform = slide.transform,
                                adjustments = slide.adjustments,
                                textLayers = slide.textLayers,
                                background = slide.effectiveBackground,
                                imageLayers = slide.imageLayers,
                                shapeLayers = slide.shapeLayers,
                                overlayBitmaps = overlayBitmaps,
                                targetWidth = spec.logicalWidth(studioUploadOrientation),
                                targetHeight = spec.logicalHeight(studioUploadOrientation),
                                previewScaleDivisor = 1,
                                includeGestureLayers = false,
                            )
                        val packed =
                            try {
                                full.packForHardware(spec.width, spec.height, studioUploadOrientation)
                            } finally {
                                full.recycle()
                            }
                        UploadPayload.SingleImage(packed)
                    }
                }

                UploadMode.SLIDESHOW_QUEUE -> {
                    val activeSlides = slideshowSlides.activeSlidesForUpload(spec.maxSlideshowSlots)
                    val packedList =
                        activeSlides.mapNotNull { slide ->
                            val slideBaseOrientation = slide.effectiveOrientation(slideshowOrientation)
                            val slideUploadOrientation =
                                targetDisplay.preferredUploadOrientation(slideBaseOrientation)
                            val rendered =
                                SlideRenderCoordinator.renderSlideFromDisk(
                                    context = context,
                                    slidesDir = activeSlidesDir,
                                    slide = slide,
                                    spec = spec,
                                    orientation = slideUploadOrientation,
                                    previewScaleDivisor = 1,
                                    includeGestureLayers = false,
                                ) ?: return@mapNotNull null
                            try {
                                rendered.packForHardware(spec.width, spec.height, slideUploadOrientation)
                            } finally {
                                rendered.recycle()
                            }
                        }
                    if (packedList.isEmpty()) {
                        null
                    } else {
                        UploadPayload.Slideshow(
                            packedSlides = packedList,
                            intervalSec = slideshowIntervalSec,
                        )
                    }
                }

                UploadMode.PLAY_STORED_SLIDESHOW -> {
                    UploadPayload.PlayStoredSlideshow(intervalSec = slideshowIntervalSec)
                }

                UploadMode.COLOR_TEST_CARD -> {
                    val argb = TestCardGenerator.generateArgb(spec.width, spec.height, label = "TINTA")
                    val indices =
                        EInkDitherer.quantize(
                            argb = argb,
                            width = spec.width,
                            height = spec.height,
                            palette = EInkPalette.SRGB_RGB,
                            algorithm = DitherAlgorithm.NONE,
                        )
                    UploadPayload.SingleImage(
                        ColumnMajorPacker.pack4bpp(indices, spec.width, spec.height),
                    )
                }

                UploadMode.CLEAR_DISPLAY -> {
                    val indices = IntArray(spec.width * spec.height) { 1 }
                    UploadPayload.ClearDisplay(
                        ColumnMajorPacker.pack4bpp(indices, spec.width, spec.height),
                    )
                }
            }
        }
    }

    fun startForegroundUpload(
        context: Context,
        targetDisplay: DisplayProfile,
        payload: UploadPayload,
    ) {
        val openAppIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        BleUploadService.startUpload(
            context = context,
            request =
                BleUploadRequest(
                    displays = listOf(targetDisplay),
                    projectSpec = targetDisplay.spec,
                    payload = payload,
                    contentIntent = openAppIntent,
                ),
        )
    }
}
