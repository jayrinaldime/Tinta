package com.tinta.feature.slideshow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.DEFAULT_SWITCH_INTERVAL_SEC
import com.tinta.core.model.MAX_SWITCH_INTERVAL_SEC
import com.tinta.core.model.MIN_SWITCH_INTERVAL_SEC
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.activeSlidesForUpload
import com.tinta.core.model.clampSwitchInterval
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ProjectRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * UI state for the unlimited Slideshow queue (top 6 active + Standby).
 */
data class SlideshowUiState(
    val activeProjectId: String? = null,
    val orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val slides: List<SlideItem> = emptyList(),
    val switchIntervalSec: Int = DEFAULT_SWITCH_INTERVAL_SEC,
    val maxActiveSlots: Int = DEFAULT_MAX_SLIDESHOW_SLOTS,
    val isCustomIntervalSelected: Boolean = false,
    val fullscreenInitialIndex: Int? = null,
) {
    val activeSlides: List<SlideItem>
        get() = slides.activeSlidesForUpload(maxActiveSlots)

    val standbySlides: List<SlideItem>
        get() = if (slides.size > maxActiveSlots) slides.drop(maxActiveSlots) else emptyList()

    val hasStandby: Boolean
        get() = slides.size > maxActiveSlots

    val activeCount: Int
        get() = activeSlides.size

    val totalCount: Int
        get() = slides.size
}

/**
 * Preset duration chips shown in the 3 × 2 **Switch Every** picker.
 */
object SwitchIntervalPresets {
    val presetSeconds: List<Int> = listOf(30, 300, 1_800, 3_600, 7_200)

    fun formatDurationShort(totalSeconds: Int): String {
        val clamped = clampSwitchInterval(totalSeconds)
        val hours = clamped / 3_600
        val minutes = (clamped % 3_600) / 60
        val seconds = clamped % 60
        return buildString {
            if (hours > 0) append("${hours}h")
            if (minutes > 0) {
                if (isNotEmpty()) append(' ')
                append("${minutes}m")
            }
            if (seconds > 0 || isEmpty()) {
                if (isNotEmpty()) append(' ')
                append("${seconds}s")
            }
        }
    }

    fun splitHms(totalSeconds: Int): Triple<Int, Int, Int> {
        val clamped = clampSwitchInterval(totalSeconds)
        val hours = clamped / 3_600
        val minutes = (clamped % 3_600) / 60
        val seconds = clamped % 60
        return Triple(hours, minutes, seconds)
    }

    fun combineHmsClamped(
        hours: Int,
        minutes: Int,
        seconds: Int,
    ): Int {
        val safeH = hours.coerceIn(0, 23)
        val safeM = minutes.coerceIn(0, 59)
        val safeS = seconds.coerceIn(0, 59)
        val total = (safeH.toLong() * 3_600L) + (safeM.toLong() * 60L) + safeS.toLong()
        return total.coerceIn(MIN_SWITCH_INTERVAL_SEC.toLong(), MAX_SWITCH_INTERVAL_SEC.toLong()).toInt()
    }
}

/**
 * State holder for the Tinta Slideshow Queue.
 *
 * Auto-saves `slideshow.json` immediately on reorder, interval change, or deletion
 * without mutating any slide UUIDs.
 */
class SlideshowViewModel(
    private val projectRepository: ProjectRepository? = null,
    private val draftManager: DraftManager? = null,
    private val ioDispatcher: CoroutineDispatcher? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SlideshowUiState())
    val uiState: StateFlow<SlideshowUiState> = _uiState.asStateFlow()

    /**
     * Replaces the queue contents with [slides] and [slideshow] for project [projectId]
     * (or `null` for an unnamed draft).
     */
    fun loadQueue(
        projectId: String?,
        slides: List<SlideItem>,
        slideshow: SlideshowConfig,
        maxActiveSlots: Int = DEFAULT_MAX_SLIDESHOW_SLOTS,
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ) {
        val clamped = clampSwitchInterval(slideshow.switchIntervalSec)
        val ordered =
            if (slideshow.slideOrder.isEmpty()) {
                slides
            } else {
                val byId = slides.associateBy { it.id }
                val fromOrder = slideshow.slideOrder.mapNotNull { byId[it] }
                val orderSet = slideshow.slideOrder.toSet()
                val extras = slides.filterNot { it.id in orderSet }
                fromOrder + extras
            }
        _uiState.value =
            SlideshowUiState(
                activeProjectId = projectId,
                orientation = orientation,
                slides = ordered,
                switchIntervalSec = clamped,
                maxActiveSlots = maxActiveSlots.coerceAtLeast(1),
                isCustomIntervalSelected = clamped !in SwitchIntervalPresets.presetSeconds,
            )
    }

    /**
     * Updates the displayed orientation for queue thumbnails and full-screen preview.
     */
    fun setOrientation(orientation: ProjectOrientation) {
        _uiState.update { it.copy(orientation = orientation) }
    }

    /**
     * Reloads slides and `slideshow.json` from [projectRepository] (when named) or
     * [draftManager] (when unnamed).
     */
    fun refreshFromStorage(projectId: String?) {
        if (projectId != null) {
            val loaded = projectRepository?.loadProject(projectId) ?: return
            loadQueue(
                projectId = loaded.metadata.id,
                slides = loaded.slides,
                slideshow = loaded.slideshow,
                maxActiveSlots = loaded.metadata.targetDevice.maxSlideshowSlots,
                orientation = loaded.metadata.orientation,
            )
        } else {
            val manager = draftManager ?: return
            loadQueue(
                projectId = null,
                slides = manager.loadDraftSlides(),
                slideshow = manager.loadDraftSlideshow(),
                maxActiveSlots = _uiState.value.maxActiveSlots,
                orientation = _uiState.value.orientation,
            )
        }
    }

    /**
     * Adds or updates a slide in the queue without changing existing slide UUIDs or positions.
     */
    fun upsertSlide(slide: SlideItem) {
        _uiState.update { state ->
            val index = state.slides.indexOfFirst { it.id == slide.id }
            val nextSlides =
                if (index >= 0) {
                    state.slides.toMutableList().apply { set(index, slide) }
                } else {
                    state.slides + slide
                }
            state.copy(slides = nextSlides)
        }
        persistSlideshow()
    }

    /**
     * Reorders the slide from [fromIndex] to [toIndex] while keeping every slide UUID intact.
     * Supports promoting any Standby slide (`07+`) directly into Active slots (`01`–`06`).
     */
    fun moveSlide(
        fromIndex: Int,
        toIndex: Int,
    ) {
        if (fromIndex == toIndex) return
        var movedAny = false
        _uiState.update { state ->
            if (fromIndex !in state.slides.indices || toIndex !in state.slides.indices) {
                return@update state
            }
            val next = state.slides.toMutableList()
            val moved = next.removeAt(fromIndex)
            next.add(toIndex, moved)
            movedAny = true
            state.copy(slides = next)
        }
        if (movedAny) {
            persistSlideshow()
        }
    }

    /**
     * Duplicates [slideId] (creating a new UUID and copying its source, thumbnail, and image
     * overlay asset files so the copy is completely independent) and inserts it directly after
     * the original slide.
     */
    fun duplicateSlide(slideId: String): SlideItem? {
        val state = _uiState.value
        val index = state.slides.indexOfFirst { it.id == slideId }
        if (index < 0) return null
        val original = state.slides[index]
        val newId = newEntityId()
        val projectId = state.activeProjectId
        val slidesDir =
            if (projectId != null) {
                projectRepository?.slidesDir(projectId)
            } else {
                draftManager?.slidesDir()
            }

        val sourceExt = original.sourceFile.substringAfterLast('.', "jpg").ifBlank { "jpg" }
        val newSourceFile = "$newId.$sourceExt"
        val newThumbFile = "$newId.thumb.png"
        val createdFiles = mutableListOf<File>()

        if (slidesDir != null) {
            val origSrc = File(slidesDir, original.sourceFile)
            if (origSrc.isFile) {
                val dstSrc = File(slidesDir, newSourceFile)
                val copied = runCatching { origSrc.copyTo(dstSrc, overwrite = true) }.isSuccess
                if (!copied) {
                    dstSrc.delete()
                    return null
                }
                createdFiles += dstSrc
            }
            val origThumb = File(slidesDir, original.thumbFile)
            if (origThumb.isFile) {
                val dstThumb = File(slidesDir, newThumbFile)
                if (runCatching { origThumb.copyTo(dstThumb, overwrite = true) }.isSuccess) {
                    createdFiles += dstThumb
                }
            }
        }

        val duplicatedImageLayers =
            original.imageLayers.map { layer ->
                val newLayerId = newEntityId()
                val ext = layer.assetFileName.substringAfterLast('.', "png").ifBlank { "png" }
                val newAssetName = "${ProjectRepository.OVERLAY_PREFIX}$newLayerId.$ext"
                if (slidesDir != null) {
                    val origAsset = File(slidesDir, layer.assetFileName)
                    if (origAsset.isFile) {
                        val dstAsset = File(slidesDir, newAssetName)
                        val copied = runCatching { origAsset.copyTo(dstAsset, overwrite = true) }.isSuccess
                        if (!copied) {
                            createdFiles.forEach { it.delete() }
                            dstAsset.delete()
                            return null
                        }
                        createdFiles += dstAsset
                    }
                }
                layer.copy(id = newLayerId, assetFileName = newAssetName)
            }

        val duplicated =
            original.copy(
                id = newId,
                sourceFile = newSourceFile,
                thumbFile = newThumbFile,
                textLayers = original.textLayers.map { it.copy(id = newEntityId()) },
                imageLayers = duplicatedImageLayers,
                shapeLayers = original.shapeLayers.map { it.copy(id = newEntityId()) },
            )

        if (projectId != null) {
            projectRepository?.saveSlide(projectId, duplicated)
        } else {
            draftManager?.saveDraftSlide(duplicated)
        }

        _uiState.update { current ->
            val currentIdx = current.slides.indexOfFirst { it.id == slideId }
            val insertAt = if (currentIdx >= 0) currentIdx + 1 else current.slides.size
            val nextSlides = current.slides.toMutableList().apply { add(insertAt, duplicated) }
            current.copy(slides = nextSlides)
        }
        persistSlideshow()
        return duplicated
    }

    /**
     * Suspends on [ioDispatcher] (when configured) to duplicate [slideId] without blocking the UI thread.
     */
    suspend fun duplicateSlideAsync(slideId: String): SlideItem? {
        val dispatcher = ioDispatcher
        return if (dispatcher != null) {
            withContext(dispatcher) { duplicateSlide(slideId) }
        } else {
            duplicateSlide(slideId)
        }
    }

    /**
     * Removes the slide with [slideId] from the queue and deletes its files from storage.
     */
    fun deleteSlide(slideId: String) {
        var removed = false
        var projectId: String? = null
        _uiState.update { current ->
            val next = current.slides.filterNot { it.id == slideId }
            if (next.size == current.slides.size) {
                return@update current
            }
            removed = true
            projectId = current.activeProjectId
            val nextFullscreen =
                when {
                    current.fullscreenInitialIndex == null -> null
                    next.isEmpty() -> null
                    else -> current.fullscreenInitialIndex.coerceAtMost(next.lastIndex)
                }
            current.copy(
                slides = next,
                fullscreenInitialIndex = nextFullscreen,
            )
        }
        if (!removed) return
        val activeProject = projectId
        val config = currentSlideshowConfig()
        runStorageWrite {
            if (activeProject != null) {
                projectRepository?.deleteSlide(activeProject, slideId)
            } else {
                draftManager?.deleteDraftSlide(slideId)
                draftManager?.updateDraftSlideshow(config)
            }
        }
    }

    /**
     * Selects a preset switch interval (or clamps any provided value to `30..65535` seconds).
     */
    fun setPresetInterval(seconds: Int) {
        val clamped = clampSwitchInterval(seconds)
        _uiState.update {
            it.copy(
                switchIntervalSec = clamped,
                isCustomIntervalSelected = false,
            )
        }
        persistSlideshow()
    }

    /**
     * Switches the **Switch Every** picker into Custom H/M/S mode.
     */
    fun selectCustomIntervalMode() {
        _uiState.update { it.copy(isCustomIntervalSelected = true) }
    }

    /**
     * Applies custom hours/minutes/seconds clamped to `30s..18h 12m 15s` (`65,535s`).
     */
    fun setCustomIntervalHms(
        hours: Int,
        minutes: Int,
        seconds: Int,
    ) {
        val clamped = SwitchIntervalPresets.combineHmsClamped(hours, minutes, seconds)
        _uiState.update {
            it.copy(
                switchIntervalSec = clamped,
                isCustomIntervalSelected = true,
            )
        }
        persistSlideshow()
    }

    /**
     * Applies a custom interval in raw seconds, clamped to `30..65535`.
     */
    fun setCustomIntervalSeconds(seconds: Int) {
        val clamped = clampSwitchInterval(seconds)
        _uiState.update {
            it.copy(
                switchIntervalSec = clamped,
                isCustomIntervalSelected = true,
            )
        }
        persistSlideshow()
    }

    fun openFullscreen(index: Int = 0) {
        val slides = _uiState.value.slides
        if (slides.isEmpty()) return
        _uiState.update { it.copy(fullscreenInitialIndex = index.coerceIn(0, slides.lastIndex)) }
    }

    fun closeFullscreen() {
        _uiState.update { it.copy(fullscreenInitialIndex = null) }
    }

    fun currentSlideshowConfig(): SlideshowConfig {
        val state = _uiState.value
        return SlideshowConfig(
            switchIntervalSec = clampSwitchInterval(state.switchIntervalSec),
            slideOrder = state.slides.map { it.id },
        )
    }

    private fun persistSlideshow() {
        val state = _uiState.value
        val config =
            SlideshowConfig(
                switchIntervalSec = clampSwitchInterval(state.switchIntervalSec),
                slideOrder = state.slides.map { it.id },
            )
        val projectId = state.activeProjectId
        runStorageWrite {
            if (projectId != null) {
                projectRepository?.updateSlideshow(projectId, config)
            } else {
                draftManager?.updateDraftSlideshow(config)
            }
        }
    }

    private fun runStorageWrite(block: () -> Unit) {
        val dispatcher = ioDispatcher
        if (dispatcher == null) {
            block()
        } else {
            viewModelScope.launch(dispatcher) { block() }
        }
    }
}
