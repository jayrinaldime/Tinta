package com.tinta.core.storage

import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.clampSwitchInterval
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Manages temporary unnamed drafts inside `cacheDir/draft/` until the user either names & saves
 * them (promoting safely into a named project under [ProjectRepository]) or discards them.
 */
class DraftManager(
    val draftDir: File,
    private val projectRepository: ProjectRepository,
    private val fileStore: AtomicFileStore = AtomicFileStore(),
    private val json: Json = TintaJson,
) {
    private val lock = Any()

    /**
     * Returns the `slides/` directory inside [draftDir].
     */
    fun slidesDir(): File = File(draftDir, ProjectRepository.SLIDES_DIR_NAME)

    /**
     * Returns `true` when the unnamed draft contains any slide JSON, copied image, or slideshow
     * entry — triggering the *"Leave unnamed project?"* guard. Ignores hidden `.tmp` files.
     */
    fun hasUnsavedUnnamedWork(): Boolean =
        synchronized(lock) {
            val slidesFolder = slidesDir()
            val hasSlideFiles =
                slidesFolder.isDirectory &&
                    slidesFolder
                        .listFiles()
                        .orEmpty()
                        .any { it.isFile && !it.name.startsWith('.') && !it.name.endsWith(".tmp") }
            if (hasSlideFiles) {
                return@synchronized true
            }
            val slideshow = readSlideshow()
            slideshow != null && slideshow.slideOrder.isNotEmpty()
        }

    /**
     * Returns the current draft [SlideshowConfig], or an empty default config when none exists.
     */
    fun loadDraftSlideshow(): SlideshowConfig =
        synchronized(lock) {
            readSlideshow() ?: SlideshowConfig()
        }

    /**
     * Returns all draft slides ordered by `slideshow.json`.
     */
    fun loadDraftSlides(): List<SlideItem> =
        synchronized(lock) {
            val slideshow = readSlideshow() ?: return@synchronized emptyList()
            val slidesFolder = slidesDir()
            slideshow.slideOrder.mapNotNull { slideId ->
                runCatching { safeChildFile(slidesFolder, "$slideId.json") }
                    .getOrNull()
                    ?.let(::readSlide)
            }
        }

    /**
     * Atomically writes a slide into the unnamed draft directory and appends its UUID to the
     * draft `slideshow.json` if missing.
     */
    fun saveDraftSlide(slide: SlideItem): SlideItem =
        synchronized(lock) {
            val slidesFolder = slidesDir()
            ensureDirectory(slidesFolder)
            val encodedSlide = json.encodeToString(SlideItem.serializer(), slide)
            fileStore.writeText(safeChildFile(slidesFolder, "${slide.id}.json"), encodedSlide)

            val slideshow = readSlideshow() ?: SlideshowConfig()
            if (slide.id !in slideshow.slideOrder) {
                writeSlideshow(slideshow.copy(slideOrder = slideshow.slideOrder + slide.id))
            }
            slide
        }

    /**
     * Deletes a draft slide (its `.json`, source, thumbnail, and any unreferenced overlay assets)
     * and removes its UUID from the draft `slideshow.json`.
     */
    fun deleteDraftSlide(slideId: String): Boolean =
        synchronized(lock) {
            val slidesFolder = slidesDir()
            val jsonFile = safeChildFile(slidesFolder, "$slideId.json")
            val existingSlide = readSlide(jsonFile)

            var changed = false
            if (jsonFile.exists()) {
                changed = jsonFile.delete() || changed
            }
            val sourceName = existingSlide?.sourceFile?.ifBlank { null } ?: "$slideId.jpg"
            val thumbName = existingSlide?.thumbFile?.ifBlank { null } ?: "$slideId.thumb.png"
            runCatching { safeChildFile(slidesFolder, sourceName) }.getOrNull()?.let { f ->
                if (f.exists()) changed = f.delete() || changed
            }
            runCatching { safeChildFile(slidesFolder, thumbName) }.getOrNull()?.let { f ->
                if (f.exists()) changed = f.delete() || changed
            }

            val removedOverlayAssets =
                existingSlide
                    ?.imageLayers
                    ?.map { it.assetFileName }
                    ?.toSet()
                    .orEmpty()

            val slideshow = readSlideshow()
            if (slideshow != null && slideId in slideshow.slideOrder) {
                writeSlideshow(slideshow.copy(slideOrder = slideshow.slideOrder.filterNot { it == slideId }))
                changed = true
            }

            if (removedOverlayAssets.isNotEmpty()) {
                val referenced = collectReferencedDraftOverlayAssets(slidesFolder, excludingSlideId = slideId)
                removedOverlayAssets.forEach { assetName ->
                    if (assetName !in referenced) {
                        runCatching { safeChildFile(slidesFolder, assetName) }.getOrNull()?.let { overlayFile ->
                            if (overlayFile.exists()) changed = overlayFile.delete() || changed
                        }
                    }
                }
            }
            changed
        }

    /**
     * Atomically updates the draft `slideshow.json` ordering and/or switch interval.
     */
    fun updateDraftSlideshow(slideshowConfig: SlideshowConfig): SlideshowConfig =
        synchronized(lock) {
            val sanitized =
                slideshowConfig.copy(
                    switchIntervalSec = clampSwitchInterval(slideshowConfig.switchIntervalSec),
                    slideOrder = slideshowConfig.slideOrder.distinct(),
                )
            writeSlideshow(sanitized)
            sanitized
        }

    /**
     * Promotes all draft slides and assets into a newly created named project under
     * [projectRepository], then clears [draftDir]. Copies files first so any I/O failure leaves
     * the draft intact and cleans up the partial project directory.
     */
    fun promoteDraftToProject(
        name: String,
        targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
        orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    ): LoadedProject =
        synchronized(lock) {
            val metadata = projectRepository.createProject(name = name, targetDevice = targetDevice)
            try {
                if (orientation != metadata.orientation) {
                    projectRepository.updateOrientation(metadata.id, orientation)
                }
                val targetSlidesDir = projectRepository.slidesDir(metadata.id)
                ensureDirectory(targetSlidesDir)

                val draftSlidesDir = slidesDir()
                if (draftSlidesDir.isDirectory) {
                    draftSlidesDir
                        .listFiles()
                        .orEmpty()
                        .filter { it.isFile && !it.name.startsWith('.') && !it.name.endsWith(".tmp") }
                        .forEach { file ->
                            val dest = safeChildFile(targetSlidesDir, file.name)
                            file.inputStream().use { input ->
                                fileStore.write(dest) { output -> input.copyTo(output) }
                            }
                        }
                }

                val draftSlideshow = readSlideshow() ?: SlideshowConfig()
                val validOrder =
                    if (draftSlideshow.slideOrder.isNotEmpty()) {
                        draftSlideshow.slideOrder
                    } else {
                        targetSlidesDir
                            .listFiles()
                            .orEmpty()
                            .filter { it.isFile && it.extension == "json" }
                            .map { it.nameWithoutExtension }
                            .sorted()
                    }

                projectRepository.updateSlideshow(
                    projectId = metadata.id,
                    slideshowConfig = draftSlideshow.copy(slideOrder = validOrder),
                )

                val loaded =
                    projectRepository.loadProject(metadata.id)
                        ?: throw IllegalStateException("Failed to load promoted project: ${metadata.id}")
                discardDraftInternal()
                loaded
            } catch (t: Throwable) {
                runCatching { projectRepository.deleteProject(metadata.id) }
                throw t
            }
        }

    /**
     * Wipes [draftDir] cleanly so discarding an unnamed draft leaves zero orphaned files.
     */
    fun discardDraft() {
        synchronized(lock) {
            discardDraftInternal()
        }
    }

    private fun discardDraftInternal() {
        if (draftDir.exists()) {
            draftDir.deleteRecursively()
        }
    }

    private fun collectReferencedDraftOverlayAssets(
        slidesFolder: File,
        excludingSlideId: String?,
    ): Set<String> {
        if (!slidesFolder.isDirectory) return emptySet()
        return buildSet {
            slidesFolder
                .listFiles()
                .orEmpty()
                .filter { it.isFile && it.extension == "json" }
                .forEach { file ->
                    if (file.nameWithoutExtension == excludingSlideId) return@forEach
                    val slide = readSlide(file) ?: return@forEach
                    slide.imageLayers.forEach { add(it.assetFileName) }
                }
        }
    }

    private fun readSlideshow(): SlideshowConfig? =
        fileStore.readJsonOrNull(
            File(draftDir, ProjectRepository.SLIDESHOW_FILE_NAME),
            json,
            SlideshowConfig.serializer(),
        )

    private fun writeSlideshow(slideshow: SlideshowConfig) {
        val encoded = json.encodeToString(SlideshowConfig.serializer(), slideshow)
        fileStore.writeText(File(draftDir, ProjectRepository.SLIDESHOW_FILE_NAME), encoded)
    }

    private fun readSlide(file: File): SlideItem? = fileStore.readJsonOrNull(file, json, SlideItem.serializer())
}
