package tinta.jayrinaldi.me

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.tinta.core.storage.ProjectSummary
import com.tinta.feature.studio.RenderedEInkResult
import java.util.concurrent.atomic.AtomicLong

/**
 * Activity-scoped [ViewModel] holding decoded Studio/Slideshow bitmaps and render-generation
 * counters across configuration changes so rotation or theme switches never require re-decoding
 * images from disk.
 */
class TintaBitmapViewModel : ViewModel() {
    var sourceBitmap by mutableStateOf<Bitmap?>(null)
    var renderedResult by mutableStateOf<RenderedEInkResult?>(null)
    var utilityPreviewBitmap by mutableStateOf<Bitmap?>(null)
    var savedProjects by mutableStateOf<List<ProjectSummary>>(emptyList())
    var hasUnsavedUnnamedDraft by mutableStateOf(false)

    val queueThumbnails = mutableStateMapOf<String, Bitmap>()
    val overlayBitmaps = mutableStateMapOf<String, Bitmap>()
    val projectThumbStrips = mutableStateMapOf<String, List<Bitmap>>()

    val renderGeneration = AtomicLong(0L)
    val fullResGeneration = AtomicLong(0L)

    fun clearCanvasBitmaps() {
        sourceBitmap = null
        renderedResult = null
    }

    fun clearProjectBitmaps() {
        sourceBitmap = null
        renderedResult = null
        queueThumbnails.clear()
        overlayBitmaps.clear()
    }

    override fun onCleared() {
        super.onCleared()
        renderedResult?.recycle()
        renderedResult = null
        sourceBitmap = null
        utilityPreviewBitmap = null
        queueThumbnails.clear()
        overlayBitmaps.clear()
        projectThumbStrips.clear()
    }
}
