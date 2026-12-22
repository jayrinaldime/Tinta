package com.tinta.core.storage

import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.clampSwitchInterval
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Manages temporary unnamed drafts inside `cacheDir/draft/` until the user either names & saves
 * them (promoting atomically into a named project under [ProjectRepository]) or discards them.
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
     * entry — triggering the *"Leave unnamed project?"* guard.
     */
    fun hasUnsavedUnnamedWork(): Boolean =
        synchronized(lock) {
            val slidesFolder = slidesDir()
            val hasSlideFiles = slidesFolder.isDirectory && !slidesFolder.listFiles().isNullOrEmpty()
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
                readSlide(File(slidesFolder, "$slideId.json"))
            }
        }

    /**
     * Atomically writes a slide into the unnamed draft directory and appends its UUID to the
     * draft `slideshow.json` if missing.
     */
    fun saveDraftSlide(slide: SlideItem): SlideItem =
        synchronized(lock) {
            val slidesFolder = slidesDir()
            if (!slidesFolder.exists() && !slidesFolder.mkdirs()) {
                throw IllegalStateException("Unable to create draft slides directory: $slidesFolder")
            }
            val encodedSlide = json.encodeToString(SlideItem.serializer(), slide)
            fileStore.writeText(File(slidesFolder, "${slide.id}.json"), encodedSlide)

            val slideshow = readSlideshow() ?: SlideshowConfig()
            if (slide.id !in slideshow.slideOrder) {
                writeSlideshow(slideshow.copy(slideOrder = slideshow.slideOrder + slide.id))
            }
            slide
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
     * [projectRepository], then clears [draftDir].
     */
    fun promoteDraftToProject(
        name: String,
        targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
    ): LoadedProject =
        synchronized(lock) {
            val metadata = projectRepository.createProject(name = name, targetDevice = targetDevice)
            val targetSlidesDir = projectRepository.slidesDir(metadata.id)
            if (!targetSlidesDir.exists() && !targetSlidesDir.mkdirs()) {
                throw IllegalStateException("Unable to create project slides directory: $targetSlidesDir")
            }

            val draftSlidesDir = slidesDir()
            if (draftSlidesDir.isDirectory) {
                draftSlidesDir.listFiles().orEmpty().forEach { file ->
                    if (file.isFile) {
                        moveFile(file, File(targetSlidesDir, file.name))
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
                }

            projectRepository.updateSlideshow(
                projectId = metadata.id,
                slideshowConfig = draftSlideshow.copy(slideOrder = validOrder),
            )

            discardDraftInternal()

            projectRepository.loadProject(metadata.id)
                ?: throw IllegalStateException("Failed to load promoted project: ${metadata.id}")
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

    private fun moveFile(
        source: File,
        target: File,
    ) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun readSlideshow(): SlideshowConfig? {
        val raw = fileStore.readTextOrNull(File(draftDir, ProjectRepository.SLIDESHOW_FILE_NAME)) ?: return null
        return try {
            json.decodeFromString(SlideshowConfig.serializer(), raw)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun writeSlideshow(slideshow: SlideshowConfig) {
        val encoded = json.encodeToString(SlideshowConfig.serializer(), slideshow)
        fileStore.writeText(File(draftDir, ProjectRepository.SLIDESHOW_FILE_NAME), encoded)
    }

    private fun readSlide(file: File): SlideItem? {
        val raw = fileStore.readTextOrNull(file) ?: return null
        return try {
            json.decodeFromString(SlideItem.serializer(), raw)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
