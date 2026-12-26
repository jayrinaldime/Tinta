package com.tinta.core.storage

import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.CropTransform
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.MAX_SWITCH_INTERVAL_SEC
import com.tinta.core.model.MIN_SWITCH_INTERVAL_SEC
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun createsThreeFileUuidLayoutAndLoadsAccurately() {
        val repo = ProjectRepository(tempFolder.newFolder("projects")) { 1_000L }
        val targetSpec = TargetDeviceSpec(model = "inkcard-A0-6", width = 552, height = 768, colorCount = 6)
        val metadata = repo.createProject(name = "Japan Trip", targetDevice = targetSpec)

        val dir = repo.projectDir(metadata.id)
        assertTrue(File(dir, ProjectRepository.PROJECT_FILE_NAME).isFile)
        assertTrue(File(dir, ProjectRepository.SLIDESHOW_FILE_NAME).isFile)
        assertTrue(File(dir, ProjectRepository.SLIDES_DIR_NAME).isDirectory)

        val slide =
            SlideItem(
                label = "Kyoto Sunset",
                sourceWidth = 1536,
                sourceHeight = 2048,
                transform = CropTransform(scale = 1.25f, offsetX = -0.05f, offsetY = 0.08f),
                textLayers = listOf(TextLayer(text = "京都の夕日")),
            )
        repo.saveSlide(metadata.id, slide)
        repo.slideSourceFile(metadata.id, slide).writeBytes(byteArrayOf(1, 2, 3))
        repo.slideThumbFile(metadata.id, slide).writeBytes(byteArrayOf(4, 5, 6))

        val loaded = repo.loadProject(metadata.id)
        assertNotNull(loaded)
        assertEquals("Japan Trip", loaded?.metadata?.name)
        assertEquals(targetSpec, loaded?.metadata?.targetDevice)
        assertEquals(listOf(slide.id), loaded?.slideshow?.slideOrder)
        assertEquals(1, loaded?.slides?.size)
        val firstSlideText =
            loaded
                ?.slides
                ?.first()
                ?.textLayers
                ?.first()
                ?.text
        assertEquals("京都の夕日", firstSlideText)

        val summaries = repo.listProjects()
        assertEquals(1, summaries.size)
        assertEquals(1, summaries.first().slideCount)
        assertNotNull(summaries.first().coverThumbFile)
    }

    @Test
    fun perSlideAutoSaveOnlyUpdatesThatSlideJson() {
        var now = 1_000L
        val repo = ProjectRepository(tempFolder.newFolder("projects")) { now }
        val metadata = repo.createProject("Auto-Save Check")

        val slideA = SlideItem(label = "Slide A", sourceWidth = 800, sourceHeight = 600)
        val slideB = SlideItem(label = "Slide B", sourceWidth = 800, sourceHeight = 600)
        repo.saveSlide(metadata.id, slideA)
        repo.saveSlide(metadata.id, slideB)

        val slideBFile = File(repo.slidesDir(metadata.id), "${slideB.id}.json")
        val slideBContentBefore = slideBFile.readText()
        val slideBModifiedBefore = slideBFile.lastModified()

        now = 5_000L
        repo.saveSlide(metadata.id, slideA.copy(label = "Slide A Edited"))

        assertEquals(slideBContentBefore, slideBFile.readText())
        assertEquals(slideBModifiedBefore, slideBFile.lastModified())
        val loaded = repo.loadProject(metadata.id)
        assertEquals(5_000L, loaded?.metadata?.updatedAtEpochMs)
        assertEquals("Slide A Edited", loaded?.slides?.first { it.id == slideA.id }?.label)
    }

    @Test
    fun reorderingUpdatesSlideshowJsonWithoutChangingSlideIdsOrFilenames() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val metadata = repo.createProject("Reorder Check")
        val first = SlideItem(label = "First", sourceWidth = 100, sourceHeight = 100)
        val second = SlideItem(label = "Second", sourceWidth = 100, sourceHeight = 100)
        val third = SlideItem(label = "Third", sourceWidth = 100, sourceHeight = 100)

        repo.saveSlide(metadata.id, first)
        repo.saveSlide(metadata.id, second)
        repo.saveSlide(metadata.id, third)

        val expectedFiles = repo.slidesDir(metadata.id).list()?.sorted()
        val updatedSlideshow =
            repo.updateSlideshow(
                metadata.id,
                SlideshowConfig(
                    switchIntervalSec = 999_999,
                    slideOrder = listOf(third.id, first.id, second.id),
                ),
            )

        assertEquals(MAX_SWITCH_INTERVAL_SEC, updatedSlideshow.switchIntervalSec)
        assertEquals(expectedFiles, repo.slidesDir(metadata.id).list()?.sorted())
        val loaded = repo.loadProject(metadata.id)
        assertEquals(listOf(third.id, first.id, second.id), loaded?.slides?.map { it.id })

        val clampedLow =
            repo.updateSlideshow(
                metadata.id,
                updatedSlideshow.copy(switchIntervalSec = 5),
            )
        assertEquals(MIN_SWITCH_INTERVAL_SEC, clampedLow.switchIntervalSec)
    }

    @Test
    fun duplicateProjectCreatesIndependentUuidsAndCopiesAssets() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val original = repo.createProject("Original")
        val slide =
            SlideItem(
                label = "Photo",
                sourceWidth = 1024,
                sourceHeight = 768,
                textLayers = listOf(TextLayer(text = "Hello")),
            )
        repo.saveSlide(original.id, slide)
        repo.slideSourceFile(original.id, slide).writeBytes(byteArrayOf(10, 20, 30))
        repo.slideThumbFile(original.id, slide).writeBytes(byteArrayOf(40, 50, 60))

        val clone = repo.duplicateProject(original.id, "Original Copy")
        assertNotEquals(original.id, clone.metadata.id)
        assertEquals("Original Copy", clone.metadata.name)
        assertEquals(1, clone.slides.size)

        val clonedSlide = clone.slides.first()
        assertNotEquals(slide.id, clonedSlide.id)
        assertNotEquals(slide.textLayers.first().id, clonedSlide.textLayers.first().id)
        assertTrue(repo.slideSourceFile(clone.metadata.id, clonedSlide).isFile)
        assertTrue(repo.slideThumbFile(clone.metadata.id, clonedSlide).isFile)
        assertEquals(
            repo.slideSourceFile(original.id, slide).readBytes().toList(),
            repo.slideSourceFile(clone.metadata.id, clonedSlide).readBytes().toList(),
        )
    }

    @Test
    fun deleteSlideAndDeleteProjectLeaveZeroOrphanedFiles() {
        val projectsDir = tempFolder.newFolder("projects")
        val repo = ProjectRepository(projectsDir)
        val metadata = repo.createProject("Delete Me")
        val slide = SlideItem(label = "Temp", sourceWidth = 552, sourceHeight = 768)
        repo.saveSlide(metadata.id, slide)
        repo.slideSourceFile(metadata.id, slide).writeBytes(byteArrayOf(1))
        repo.slideThumbFile(metadata.id, slide).writeBytes(byteArrayOf(2))

        assertTrue(repo.deleteSlide(metadata.id, slide.id))
        assertTrue(repo.slidesDir(metadata.id).listFiles().isNullOrEmpty())
        val remainingSlideIds =
            repo
                .loadProject(metadata.id)
                ?.slideshow
                ?.slideOrder
                .orEmpty()
        assertTrue(remainingSlideIds.isEmpty())

        assertTrue(repo.deleteProject(metadata.id))
        assertFalse(repo.projectDir(metadata.id).exists())
        assertNull(repo.loadProject(metadata.id))
        assertTrue(projectsDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun persistsUnlimitedSlidesAndPreservesTargetDeviceMetadata() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val spec = TargetDeviceSpec(model = "inkcard-B0-6", width = 800, height = 1200, colorCount = 6)
        val metadata = repo.createProject("Ten Slides", targetDevice = spec)

        val slides =
            (1..10).map { index ->
                SlideItem(
                    label = "Slide $index",
                    sourceWidth = 1000,
                    sourceHeight = 1500,
                )
            }
        slides.forEach { repo.saveSlide(metadata.id, it) }

        val loaded = repo.loadProject(metadata.id)
        assertNotNull(loaded)
        assertEquals(10, loaded?.slides?.size)
        assertEquals(slides.map { it.id }, loaded?.slideshow?.slideOrder)
        assertEquals(spec, loaded?.metadata?.targetDevice)
    }

    @Test
    fun draftManagerTracksPromotesAndDiscardsCleanly() {
        val projectsDir = tempFolder.newFolder("projects")
        val draftDir = tempFolder.newFolder("draft")
        val repo = ProjectRepository(projectsDir)
        val draftManager = DraftManager(draftDir = draftDir, projectRepository = repo)

        assertFalse(draftManager.hasUnsavedUnnamedWork())

        val slide = SlideItem(label = "Draft Slide", sourceWidth = 552, sourceHeight = 768)
        draftManager.saveDraftSlide(slide)
        File(draftManager.slidesDir(), slide.sourceFile).writeBytes(byteArrayOf(7, 8, 9))
        assertTrue(draftManager.hasUnsavedUnnamedWork())

        val promoted = draftManager.promoteDraftToProject(name = "Saved Draft")
        assertFalse(draftManager.hasUnsavedUnnamedWork())
        assertFalse(draftDir.exists())
        assertEquals("Saved Draft", promoted.metadata.name)
        assertEquals(listOf(slide.id), promoted.slideshow.slideOrder)
        assertTrue(repo.slideSourceFile(promoted.metadata.id, slide).isFile)

        val secondDraftSlide = SlideItem(label = "Discard Me", sourceWidth = 552, sourceHeight = 768)
        draftManager.saveDraftSlide(secondDraftSlide)
        assertTrue(draftManager.hasUnsavedUnnamedWork())

        draftManager.discardDraft()
        assertFalse(draftManager.hasUnsavedUnnamedWork())
        assertFalse(draftDir.exists())
    }

    @Test
    fun imageDownsampleMathCapsLongEdgeAndKeepsAspectRatio() {
        val (smallW, smallH) = ImageDownsampleMath.computeTargetDimensions(1200, 900, 2048)
        assertEquals(1200, smallW)
        assertEquals(900, smallH)

        val (largeW, largeH) = ImageDownsampleMath.computeTargetDimensions(4096, 3072, 2048)
        assertEquals(2048, largeW)
        assertEquals(1536, largeH)

        assertEquals(2, ImageDownsampleMath.calculateInSampleSize(4096, 3072, 2048))
        assertEquals(1, ImageDownsampleMath.calculateInSampleSize(1500, 1000, 2048))
    }

    @Test
    fun savesAndReloadsPhotolessSignboardSlides() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val project = repo.createProject("Signboards")
        val solidSlide =
            SlideItem(
                label = "Solid Sign",
                sourceWidth = 552,
                sourceHeight = 768,
                background = CanvasBackground.Solid("#FFFF00"),
                textLayers = listOf(TextLayer(text = "IN A MEETING")),
            )
        val gradientSlide =
            SlideItem(
                label = "Gradient Sign",
                sourceWidth = 552,
                sourceHeight = 768,
                background =
                    CanvasBackground.gradient(
                        colorsHex = listOf("#FF0000", "#0000FF"),
                        direction = GradientDirection.DIAGONAL_TR_BL,
                    ),
                textLayers = listOf(TextLayer(text = "OPEN")),
            )

        // Persist without creating any .jpg source files on disk
        repo.saveSlide(project.id, solidSlide)
        repo.saveSlide(project.id, gradientSlide)

        assertFalse(repo.slideSourceFile(project.id, solidSlide).exists())
        assertFalse(repo.slideSourceFile(project.id, gradientSlide).exists())

        val loaded = requireNotNull(repo.loadProject(project.id))
        assertEquals(2, loaded.slides.size)
        assertEquals(CanvasBackground.Solid("#FFFF00"), loaded.slides[0].effectiveBackground)
        assertEquals(
            CanvasBackground.gradient(listOf("#FF0000", "#0000FF"), GradientDirection.DIAGONAL_TR_BL),
            loaded.slides[1].effectiveBackground,
        )
    }

    @Test
    fun overlayAssetsPersistDuplicateAndCleanUpWhenUnreferenced() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val project = repo.createProject("Designs")

        val sharedAsset = "${ProjectRepository.OVERLAY_PREFIX}shared.png"
        val uniqueAsset = "${ProjectRepository.OVERLAY_PREFIX}unique.png"
        val sharedFile = repo.overlayAssetFile(project.id, sharedAsset)
        val uniqueFile = repo.overlayAssetFile(project.id, uniqueAsset)
        sharedFile.parentFile?.mkdirs()
        sharedFile.writeBytes(byteArrayOf(1, 2, 3))
        uniqueFile.writeBytes(byteArrayOf(4, 5, 6))

        val slide1 =
            SlideItem(
                label = "Slide 1",
                sourceWidth = 552,
                sourceHeight = 768,
                imageLayers =
                    listOf(
                        ImageLayer(assetFileName = sharedAsset, zIndex = 0),
                        ImageLayer(assetFileName = uniqueAsset, zIndex = 1),
                    ),
                shapeLayers =
                    listOf(
                        ShapeLayer(type = ShapeType.ARROW, strokeColorHex = "#FF0000", zIndex = 2),
                    ),
            )
        val slide2 =
            SlideItem(
                label = "Slide 2",
                sourceWidth = 552,
                sourceHeight = 768,
                imageLayers = listOf(ImageLayer(assetFileName = sharedAsset, zIndex = 0)),
            )
        repo.saveSlide(project.id, slide1)
        repo.saveSlide(project.id, slide2)

        // Duplicate project clones overlay PNGs under fresh names
        val duplicated = repo.duplicateProject(project.id, "Designs Copy")
        val dupSlide1 = duplicated.slides[0]
        assertEquals(2, dupSlide1.imageLayers.size)
        assertEquals(1, dupSlide1.shapeLayers.size)
        assertTrue(repo.overlayAssetFile(duplicated.metadata.id, dupSlide1.imageLayers[0].assetFileName).isFile)
        assertTrue(repo.overlayAssetFile(duplicated.metadata.id, dupSlide1.imageLayers[1].assetFileName).isFile)

        // Deleting slide1 removes uniqueAsset but keeps sharedAsset (still referenced by slide2)
        assertTrue(repo.deleteSlide(project.id, slide1.id))
        assertFalse(uniqueFile.exists())
        assertTrue(sharedFile.exists())

        // Deleting slide2 now removes sharedAsset as well
        assertTrue(repo.deleteSlide(project.id, slide2.id))
        assertFalse(sharedFile.exists())
    }

    @Test
    fun `path traversal segments are rejected by ProjectRepository`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-traversal"))
        val badIds = listOf("", " ", "..", ".", "../escape", "a/b", "a\\b")
        badIds.forEach { bad ->
            var threw = false
            try {
                repo.projectDir(bad)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected IllegalArgumentException for '$bad'", threw)
        }
    }

    @Test
    fun `deleteDraftSlide removes slide json and clears unsaved draft status`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-del"))
        val draft = DraftManager(tempFolder.newFolder("draft-del"), repo)
        val slide = SlideItem(label = "Temp", sourceWidth = 552, sourceHeight = 768)
        draft.saveDraftSlide(slide)
        File(draft.slidesDir(), slide.sourceFile).writeBytes(byteArrayOf(1, 2, 3))
        File(draft.slidesDir(), slide.thumbFile).writeBytes(byteArrayOf(4, 5, 6))
        assertTrue(draft.hasUnsavedUnnamedWork())

        assertTrue(draft.deleteDraftSlide(slide.id))
        assertFalse(File(draft.slidesDir(), "${slide.id}.json").exists())
        assertFalse(File(draft.slidesDir(), slide.sourceFile).exists())
        assertFalse(File(draft.slidesDir(), slide.thumbFile).exists())
        assertFalse(draft.hasUnsavedUnnamedWork())
    }

    @Test
    fun `promoteDraftToProject preserves landscape orientation and clears draft`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-promo"))
        val draft = DraftManager(tempFolder.newFolder("draft-promo"), repo)
        val slide =
            SlideItem(
                label = "Wide",
                sourceWidth = 768,
                sourceHeight = 552,
                orientation = com.tinta.core.model.ProjectOrientation.LANDSCAPE_CW,
            )
        draft.saveDraftSlide(slide)

        val promoted =
            draft.promoteDraftToProject(
                name = "Landscape Draft",
                orientation = com.tinta.core.model.ProjectOrientation.LANDSCAPE_CW,
            )
        assertEquals(com.tinta.core.model.ProjectOrientation.LANDSCAPE_CW, promoted.metadata.orientation)
        assertEquals(1, promoted.slides.size)
        assertFalse(draft.hasUnsavedUnnamedWork())
    }
}
