package com.tinta.core.storage

import com.tinta.core.model.ProjectMetadata
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.clampSwitchInterval
import com.tinta.core.model.newEntityId
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Lightweight metadata summary used by the Saved Projects drawer and visual thumbnail map.
 */
data class ProjectSummary(
    val metadata: ProjectMetadata,
    val slideCount: Int,
    val switchIntervalSec: Int,
    val coverThumbFile: File?,
)

/**
 * Full hydrated project containing metadata, slideshow ordering/interval, and ordered slides.
 */
data class LoadedProject(
    val metadata: ProjectMetadata,
    val slideshow: SlideshowConfig,
    val slides: List<SlideItem>,
    val projectDir: File,
)

/**
 * Pure filesystem + JSON repository for non-destructive Tinta projects using the 3-file UUID layout:
 * - `project.json` ([ProjectMetadata])
 * - `slideshow.json` ([SlideshowConfig])
 * - `slides/<slide-uuid>.json` ([SlideItem]), plus `<slide-uuid>.jpg` and `<slide-uuid>.thumb.png`
 */
class ProjectRepository(
    val projectsDir: File,
    private val fileStore: AtomicFileStore = AtomicFileStore(),
    private val json: Json = TintaJson,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    /**
     * Returns the directory path for project [projectId].
     */
    fun projectDir(projectId: String): File = safeChildFile(projectsDir, projectId)

    /**
     * Returns the `slides/` directory path for project [projectId].
     */
    fun slidesDir(projectId: String): File = File(projectDir(projectId), SLIDES_DIR_NAME)

    /**
     * Returns the copied original image file path for [slide] inside project [projectId].
     */
    fun slideSourceFile(
        projectId: String,
        slide: SlideItem,
    ): File = safeChildFile(slidesDir(projectId), slide.sourceFile)

    /**
     * Returns the cached thumbnail file path for [slide] inside project [projectId].
     */
    fun slideThumbFile(
        projectId: String,
        slide: SlideItem,
    ): File = safeChildFile(slidesDir(projectId), slide.thumbFile)

    /**
     * Returns the local overlay asset file path for [assetFileName] inside project [projectId].
     */
    fun overlayAssetFile(
        projectId: String,
        assetFileName: String,
    ): File = safeChildFile(slidesDir(projectId), assetFileName)

    /**
     * Lists all valid projects sorted by most recently updated first.
     */
    fun listProjects(): List<ProjectSummary> =
        synchronized(lock) {
            if (!projectsDir.isDirectory) {
                return@synchronized emptyList()
            }
            val dirs = projectsDir.listFiles()?.filter { it.isDirectory } ?: return@synchronized emptyList()
            dirs
                .mapNotNull { dir -> readProjectSummary(dir) }
                .sortedByDescending { it.metadata.updatedAtEpochMs }
        }

    /**
     * Creates a new named project with a fresh UUID folder, `project.json`, empty `slideshow.json`,
     * and `slides/` directory.
     */
    fun createProject(
        name: String,
        targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
    ): ProjectMetadata {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Project name must not be blank." }
        return synchronized(lock) {
            val now = clock()
            val metadata =
                ProjectMetadata(
                    id = newEntityId(),
                    name = trimmed,
                    targetDevice = targetDevice,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                )
            val dir = projectDir(metadata.id)
            val slidesFolder = File(dir, SLIDES_DIR_NAME)
            try {
                ensureDirectory(slidesFolder)
                writeMetadata(dir, metadata)
                writeSlideshow(dir, SlideshowConfig())
                metadata
            } catch (t: Throwable) {
                runCatching { dir.deleteRecursively() }
                throw t
            }
        }
    }

    /**
     * Loads `project.json`, `slideshow.json`, and resolves `slides/<slide-uuid>.json` in the order
     * defined exclusively by [SlideshowConfig.slideOrder]. Returns `null` if the project is missing
     * or corrupt.
     */
    fun loadProject(projectId: String): LoadedProject? =
        synchronized(lock) {
            val dir = projectDir(projectId)
            val metadata = readMetadata(dir) ?: return@synchronized null
            val slideshow = readSlideshow(dir) ?: SlideshowConfig()
            val slidesFolder = File(dir, SLIDES_DIR_NAME)
            val orderedSlides =
                slideshow.slideOrder.mapNotNull { slideId ->
                    runCatching { safeChildFile(slidesFolder, "$slideId.json") }
                        .getOrNull()
                        ?.let(::readSlide)
                }
            LoadedProject(
                metadata = metadata,
                slideshow = slideshow,
                slides = orderedSlides,
                projectDir = dir,
            )
        }

    /**
     * Atomically writes **only** `slides/<slide-uuid>.json` and updates `project.json`'s
     * `updatedAtEpochMs`. If [addToSlideshowIfMissing] is `true` and [slide.id] is not yet in
     * `slideshow.json`, appends it to `slideOrder`.
     */
    fun saveSlide(
        projectId: String,
        slide: SlideItem,
        addToSlideshowIfMissing: Boolean = true,
    ): SlideItem =
        synchronized(lock) {
            val dir = requireExistingProjectDir(projectId)
            val metadata = requireMetadata(dir)
            val slidesFolder = File(dir, SLIDES_DIR_NAME)
            ensureDirectory(slidesFolder)

            writeSlide(safeChildFile(slidesFolder, "${slide.id}.json"), slide)

            if (addToSlideshowIfMissing) {
                val slideshow = readSlideshow(dir) ?: SlideshowConfig()
                if (slide.id !in slideshow.slideOrder) {
                    writeSlideshow(dir, slideshow.copy(slideOrder = slideshow.slideOrder + slide.id))
                }
            }

            writeMetadata(dir, metadata.copy(updatedAtEpochMs = clock()))
            slide
        }

    /**
     * Atomically writes `slideshow.json` (slide order and/or switch interval) and refreshes
     * `project.json`'s `updatedAtEpochMs`.
     */
    fun updateSlideshow(
        projectId: String,
        slideshowConfig: SlideshowConfig,
    ): SlideshowConfig =
        synchronized(lock) {
            val dir = requireExistingProjectDir(projectId)
            val sanitized =
                slideshowConfig.copy(
                    switchIntervalSec = clampSwitchInterval(slideshowConfig.switchIntervalSec),
                    slideOrder = slideshowConfig.slideOrder.distinct(),
                )
            writeSlideshow(dir, sanitized)
            readMetadata(dir)?.let { metadata ->
                writeMetadata(dir, metadata.copy(updatedAtEpochMs = clock()))
            }
            sanitized
        }

    /**
     * Renames the project to [newName], updating **only** `project.json`.
     */
    fun renameProject(
        projectId: String,
        newName: String,
    ): ProjectMetadata {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Project name must not be blank." }
        return synchronized(lock) {
            val dir = requireExistingProjectDir(projectId)
            val metadata = requireMetadata(dir)
            val updated =
                metadata.copy(
                    name = trimmed,
                    updatedAtEpochMs = clock(),
                )
            writeMetadata(dir, updated)
            updated
        }
    }

    /**
     * Updates the project's logical [orientation], writing **only** `project.json`.
     */
    fun updateOrientation(
        projectId: String,
        orientation: ProjectOrientation,
    ): ProjectMetadata =
        synchronized(lock) {
            val dir = requireExistingProjectDir(projectId)
            val metadata = requireMetadata(dir)
            val updated =
                metadata.copy(
                    orientation = orientation,
                    updatedAtEpochMs = clock(),
                )
            writeMetadata(dir, updated)
            updated
        }

    /**
     * Clones project [projectId] into a fresh project UUID with fresh slide UUIDs, fresh text layer
     * UUIDs, and copied `.jpg`, `.thumb.png`, and `.json` files.
     */
    fun duplicateProject(
        projectId: String,
        newName: String,
    ): LoadedProject {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Project name must not be blank." }
        return synchronized(lock) {
            val sourceDir = requireExistingProjectDir(projectId)
            val sourceMetadata = requireMetadata(sourceDir)
            val sourceSlideshow = readSlideshow(sourceDir) ?: SlideshowConfig()
            val sourceSlidesFolder = File(sourceDir, SLIDES_DIR_NAME)

            val now = clock()
            val newProjectId = newEntityId()
            val targetDir = projectDir(newProjectId)
            val targetSlidesFolder = File(targetDir, SLIDES_DIR_NAME)
            try {
                ensureDirectory(targetSlidesFolder)

                val newMetadata =
                    sourceMetadata.copy(
                        id = newProjectId,
                        name = trimmed,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                    )

                val newSlideOrder = mutableListOf<String>()
                val newSlides = mutableListOf<SlideItem>()

                for (oldSlideId in sourceSlideshow.slideOrder) {
                    val oldSlideFile =
                        runCatching { safeChildFile(sourceSlidesFolder, "$oldSlideId.json") }.getOrNull() ?: continue
                    val oldSlide = readSlide(oldSlideFile) ?: continue
                    val newSlideId = newEntityId()
                    val newSourceFileName = "$newSlideId.jpg"
                    val newThumbFileName = "$newSlideId.thumb.png"

                    runCatching { safeChildFile(sourceSlidesFolder, oldSlide.sourceFile) }.getOrNull()?.let { src ->
                        copyIfExists(src, safeChildFile(targetSlidesFolder, newSourceFileName))
                    }
                    runCatching { safeChildFile(sourceSlidesFolder, oldSlide.thumbFile) }.getOrNull()?.let { thumb ->
                        copyIfExists(thumb, safeChildFile(targetSlidesFolder, newThumbFileName))
                    }

                    val clonedImageLayers =
                        oldSlide.imageLayers.map { img ->
                            val newImgId = newEntityId()
                            val ext =
                                img.assetFileName
                                    .substringAfterLast('.', missingDelimiterValue = "png")
                                    .ifBlank { "png" }
                            val newAssetName = "$OVERLAY_PREFIX$newImgId.$ext"
                            val srcAsset =
                                runCatching { safeChildFile(sourceSlidesFolder, img.assetFileName) }.getOrNull()
                            if (srcAsset != null) {
                                copyIfExists(srcAsset, safeChildFile(targetSlidesFolder, newAssetName))
                            }
                            img.copy(id = newImgId, assetFileName = newAssetName)
                        }

                    val clonedSlide =
                        oldSlide.copy(
                            id = newSlideId,
                            sourceFile = newSourceFileName,
                            thumbFile = newThumbFileName,
                            textLayers = oldSlide.textLayers.map { it.copy(id = newEntityId()) },
                            imageLayers = clonedImageLayers,
                            shapeLayers = oldSlide.shapeLayers.map { it.copy(id = newEntityId()) },
                        )
                    writeSlide(safeChildFile(targetSlidesFolder, "$newSlideId.json"), clonedSlide)
                    newSlideOrder += newSlideId
                    newSlides += clonedSlide
                }

                val newSlideshow =
                    sourceSlideshow.copy(
                        switchIntervalSec = clampSwitchInterval(sourceSlideshow.switchIntervalSec),
                        slideOrder = newSlideOrder,
                    )
                writeMetadata(targetDir, newMetadata)
                writeSlideshow(targetDir, newSlideshow)

                LoadedProject(
                    metadata = newMetadata,
                    slideshow = newSlideshow,
                    slides = newSlides,
                    projectDir = targetDir,
                )
            } catch (t: Throwable) {
                runCatching { targetDir.deleteRecursively() }
                throw t
            }
        }
    }

    /**
     * Deletes slide [slideId] (its `.json`, `.jpg`, and `.thumb.png` files) and removes its UUID
     * from `slideshow.json`. Returns `true` if anything was deleted or removed.
     */
    fun deleteSlide(
        projectId: String,
        slideId: String,
    ): Boolean =
        synchronized(lock) {
            val dir = projectDir(projectId)
            if (!dir.isDirectory) {
                return@synchronized false
            }
            val slidesFolder = File(dir, SLIDES_DIR_NAME)
            val jsonFile = safeChildFile(slidesFolder, "$slideId.json")
            val existingSlide = readSlide(jsonFile)

            val sourceName = existingSlide?.sourceFile?.ifBlank { null } ?: "$slideId.jpg"
            val thumbName = existingSlide?.thumbFile?.ifBlank { null } ?: "$slideId.thumb.png"

            var changed = false
            if (jsonFile.exists()) {
                changed = jsonFile.delete() || changed
            }
            runCatching { safeChildFile(slidesFolder, sourceName) }.getOrNull()?.let { sourceFile ->
                if (sourceFile.exists()) {
                    changed = sourceFile.delete() || changed
                }
            }
            runCatching { safeChildFile(slidesFolder, thumbName) }.getOrNull()?.let { thumbFile ->
                if (thumbFile.exists()) {
                    changed = thumbFile.delete() || changed
                }
            }

            val removedOverlayAssets =
                existingSlide
                    ?.imageLayers
                    ?.map { it.assetFileName }
                    ?.toSet()
                    .orEmpty()

            val slideshow = readSlideshow(dir)
            if (slideshow != null && slideId in slideshow.slideOrder) {
                writeSlideshow(dir, slideshow.copy(slideOrder = slideshow.slideOrder.filterNot { it == slideId }))
                changed = true
            }

            if (removedOverlayAssets.isNotEmpty()) {
                val referencedAssets = collectReferencedOverlayAssets(dir, excludingSlideId = slideId)
                removedOverlayAssets.forEach { assetName ->
                    if (assetName !in referencedAssets) {
                        runCatching { safeChildFile(slidesFolder, assetName) }.getOrNull()?.let { overlayFile ->
                            if (overlayFile.exists()) {
                                changed = overlayFile.delete() || changed
                            }
                        }
                    }
                }
            }

            if (changed) {
                val metadata = readMetadata(dir)
                if (metadata != null) {
                    writeMetadata(dir, metadata.copy(updatedAtEpochMs = clock()))
                }
            }
            changed
        }

    /**
     * Deletes an overlay asset file if no slide in [projectId] references [assetFileName].
     */
    fun deleteOverlayAssetIfUnused(
        projectId: String,
        assetFileName: String,
    ): Boolean =
        synchronized(lock) {
            val dir = projectDir(projectId)
            if (!dir.isDirectory) return@synchronized false
            val referenced = collectReferencedOverlayAssets(dir, excludingSlideId = null)
            if (assetFileName in referenced) return@synchronized false
            val overlayFile = safeChildFile(File(dir, SLIDES_DIR_NAME), assetFileName)
            overlayFile.exists() && overlayFile.delete()
        }

    private fun collectReferencedOverlayAssets(
        dir: File,
        excludingSlideId: String?,
    ): Set<String> {
        val slidesFolder = File(dir, SLIDES_DIR_NAME)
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

    /**
     * Recursively deletes the project directory for [projectId].
     */
    fun deleteProject(projectId: String): Boolean =
        synchronized(lock) {
            val dir = projectDir(projectId)
            if (!dir.exists()) {
                return@synchronized false
            }
            dir.deleteRecursively()
        }

    private fun readProjectSummary(dir: File): ProjectSummary? {
        val metadata = readMetadata(dir) ?: return null
        val slideshow = readSlideshow(dir) ?: SlideshowConfig()
        val slidesFolder = File(dir, SLIDES_DIR_NAME)
        val firstSlideId = slideshow.slideOrder.firstOrNull()
        val coverThumb =
            firstSlideId
                ?.let { slideId ->
                    val slide =
                        runCatching { safeChildFile(slidesFolder, "$slideId.json") }
                            .getOrNull()
                            ?.let(::readSlide)
                    val thumbName = slide?.thumbFile?.ifBlank { null } ?: "$slideId.thumb.png"
                    runCatching { safeChildFile(slidesFolder, thumbName) }
                        .getOrNull()
                        ?.takeIf { it.isFile }
                }
        return ProjectSummary(
            metadata = metadata,
            slideCount = slideshow.slideOrder.size,
            switchIntervalSec = clampSwitchInterval(slideshow.switchIntervalSec),
            coverThumbFile = coverThumb,
        )
    }

    private fun requireExistingProjectDir(projectId: String): File {
        val dir = projectDir(projectId)
        require(dir.isDirectory) { "Project does not exist: $projectId" }
        return dir
    }

    private fun requireMetadata(dir: File): ProjectMetadata =
        readMetadata(dir) ?: throw IllegalStateException("Missing or corrupt $PROJECT_FILE_NAME in $dir")

    private fun readMetadata(dir: File): ProjectMetadata? =
        fileStore.readJsonOrNull(File(dir, PROJECT_FILE_NAME), json, ProjectMetadata.serializer())

    private fun writeMetadata(
        dir: File,
        metadata: ProjectMetadata,
    ) {
        val encoded = json.encodeToString(ProjectMetadata.serializer(), metadata)
        fileStore.writeText(File(dir, PROJECT_FILE_NAME), encoded)
    }

    private fun readSlideshow(dir: File): SlideshowConfig? =
        fileStore.readJsonOrNull(File(dir, SLIDESHOW_FILE_NAME), json, SlideshowConfig.serializer())

    private fun writeSlideshow(
        dir: File,
        slideshow: SlideshowConfig,
    ) {
        val encoded = json.encodeToString(SlideshowConfig.serializer(), slideshow)
        fileStore.writeText(File(dir, SLIDESHOW_FILE_NAME), encoded)
    }

    private fun readSlide(file: File): SlideItem? = fileStore.readJsonOrNull(file, json, SlideItem.serializer())

    private fun writeSlide(
        file: File,
        slide: SlideItem,
    ) {
        val encoded = json.encodeToString(SlideItem.serializer(), slide)
        fileStore.writeText(file, encoded)
    }

    private fun copyIfExists(
        source: File,
        target: File,
    ) {
        if (!source.isFile) {
            return
        }
        source.inputStream().use { input ->
            fileStore.write(target) { output -> input.copyTo(output) }
        }
    }

    companion object {
        const val PROJECT_FILE_NAME: String = "project.json"
        const val SLIDESHOW_FILE_NAME: String = "slideshow.json"
        const val SLIDES_DIR_NAME: String = "slides"
        const val OVERLAY_PREFIX: String = "overlay-"
    }
}
