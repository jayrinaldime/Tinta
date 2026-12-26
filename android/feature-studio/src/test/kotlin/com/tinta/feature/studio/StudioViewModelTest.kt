package com.tinta.feature.studio

import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.GradientDirection
import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.ShapeType
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ProjectRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createDeps(): Pair<ProjectRepository, DraftManager> {
        val projectsDir = tempFolder.newFolder("projects")
        val draftDir = tempFolder.newFolder("draft")
        val repo = ProjectRepository(projectsDir)
        val drafts = DraftManager(draftDir, repo)
        return repo to drafts
    }

    @Test
    fun textLayerLifecycleAndMagneticRotationSnap() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)
            vm.startWithNewPhoto(label = "Sunset", sourceWidth = 1000, sourceHeight = 1400)

            val layer = requireNotNull(vm.addTextLayer("HELLO"))
            assertEquals(layer.id, vm.uiState.value.selectedTextLayerId)

            vm.moveTextLayer(layer.id, 0.1f, 0.25f)
            assertEquals(
                0.6f,
                vm.uiState.value.selectedTextLayer!!
                    .x,
                0.001f,
            )
            assertEquals(
                0.47f,
                vm.uiState.value.selectedTextLayer!!
                    .y,
                0.001f,
            )

            vm.scaleTextLayer(layer.id, 1.5f)
            assertEquals(
                60f,
                vm.uiState.value.selectedTextLayer!!
                    .sizeSp,
                0.001f,
            )

            // Free rotation outside snap zone
            vm.rotateTextLayer(layer.id, 18f)
            assertEquals(
                18f,
                vm.uiState.value.selectedTextLayer!!
                    .rotationDeg,
                0.001f,
            )

            // Magnetic snap back to 0 degrees when within ±5°
            vm.rotateTextLayer(layer.id, -15f)
            assertEquals(
                0f,
                vm.uiState.value.selectedTextLayer!!
                    .rotationDeg,
                0.001f,
            )

            vm.setTextLayerFont(layer.id, TextFont.CLEAN)
            vm.setTextLayerStyle(layer.id, TextBoxStyle.PILL)
            vm.setTextLayerColorHex(layer.id, "#FF0000")
            val updated = requireNotNull(vm.uiState.value.selectedTextLayer)
            assertEquals(TextFont.CLEAN, updated.font)
            assertEquals(TextBoxStyle.PILL, updated.style)
            assertEquals("#FF0000", updated.colorHex)

            vm.deleteTextLayer(layer.id)
            assertNull(vm.uiState.value.selectedTextLayerId)
            assertTrue(
                vm.uiState.value.slide!!
                    .textLayers
                    .isEmpty(),
            )
        }

    @Test
    fun presetSwitchingAndCropTransformReset() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)
            vm.startWithNewPhoto(label = "Mountain", sourceWidth = 800, sourceHeight = 1200)

            vm.selectPreset(ProcessingPreset.ADAPTIVE_ATKINSON)
            var adj =
                vm.uiState.value.slide!!
                    .adjustments
            assertEquals(ProcessingPreset.ADAPTIVE_ATKINSON, adj.preset)
            assertTrue(adj.useAppOptimizer)

            vm.selectPreset(ProcessingPreset.CRISP_GRAPHIC)
            adj =
                vm.uiState.value.slide!!
                    .adjustments
            assertEquals(ProcessingPreset.CRISP_GRAPHIC, adj.preset)
            assertEquals(1.0f, adj.brightness, 0.001f)

            vm.applyTransformDelta(scaleFactor = 2.5f, panDx = 0.2f, panDy = -0.1f)
            vm.rotate90()
            var transform =
                vm.uiState.value.slide!!
                    .transform
            assertEquals(2.5f, transform.scale, 0.001f)
            assertEquals(90, transform.rotationDegrees)

            vm.resetTransform()
            transform =
                vm.uiState.value.slide!!
                    .transform
            assertEquals(1f, transform.scale, 0.001f)
            assertEquals(0, transform.rotationDegrees)
            assertEquals(0f, transform.offsetX, 0.001f)
        }

    @Test
    fun namedProjectAutoSavesSlideWhileUnnamedDraftUsesDraftManager() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)

            // Unnamed draft mode: should persist to DraftManager only
            val draftSlide = vm.startWithNewPhoto(label = "Draft", sourceWidth = 600, sourceHeight = 800)
            vm.addTextLayer("Draft Note")
            assertTrue(repo.listProjects().isEmpty())
            assertTrue(drafts.hasUnsavedUnnamedWork())
            assertEquals(1, drafts.loadDraftSlides().size)
            assertEquals(draftSlide.id, drafts.loadDraftSlides().first().id)

            // Named project mode: should auto-save slide JSON on edits
            val project = repo.createProject("Desk Art")
            vm.setActiveProjectId(project.id)
            vm.rotate90()

            val loaded = requireNotNull(repo.loadProject(project.id))
            assertEquals(1, loaded.slides.size)
            assertEquals(
                90,
                loaded.slides
                    .first()
                    .transform.rotationDegrees,
            )
            assertEquals(
                "Draft Note",
                loaded.slides
                    .first()
                    .textLayers
                    .first()
                    .text,
            )
        }

    @Test
    fun loadExistingSlideForNonDestructiveReEditing() =
        runTest {
            val (repo, drafts) = createDeps()
            val project = repo.createProject("Saved Gallery")
            val vm = StudioViewModel(repo, drafts)
            vm.setActiveProjectId(project.id)
            val original = vm.startWithNewPhoto(label = "Cat", sourceWidth = 900, sourceHeight = 1200)
            val layer = requireNotNull(vm.addTextLayer("にゃー"))
            vm.rotateTextLayer(layer.id, 12f)

            // Simulate reopening the slide in a fresh ViewModel
            val reopenedVm = StudioViewModel(repo, drafts)
            val reloaded = requireNotNull(repo.loadProject(project.id)).slides.first()
            reopenedVm.loadSlide(project.id, reloaded)

            assertNotNull(reopenedVm.uiState.value.slide)
            assertEquals(
                original.id,
                reopenedVm.uiState.value.slide!!
                    .id,
            )
            assertEquals(
                1,
                reopenedVm.uiState.value.slide!!
                    .textLayers.size,
            )
            assertEquals(
                "にゃー",
                reopenedVm.uiState.value.slide!!
                    .textLayers
                    .first()
                    .text,
            )
            assertEquals(
                12f,
                reopenedVm.uiState.value.slide!!
                    .textLayers
                    .first()
                    .rotationDeg,
                0.001f,
            )
        }

    @Test
    fun focusedBackgroundModeTransitionsAndGradientStopEditing() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)

            // Start a gradient signboard without any photo
            vm.startWithBackground(CanvasBackground.Gradient(), enterBackgroundEditor = true)
            assertTrue(vm.uiState.value.isEditingBackground)
            assertTrue(vm.uiState.value.isFocusedMode)

            // Add stops up to 4 max, change direction, and update stop color
            vm.addGradientStop("#00FF00")
            vm.addGradientStop("#0000FF")
            vm.addGradientStop("#000000") // Ignored beyond max 4
            val grad =
                vm.uiState.value.slide!!
                    .effectiveBackground as CanvasBackground.Gradient
            assertEquals(4, grad.clampedColors().size)

            vm.setGradientDirection(GradientDirection.HORIZONTAL)
            vm.updateGradientStopColor(1, "#FFFFFF")
            vm.removeGradientStop(3)
            val updatedGrad =
                vm.uiState.value.slide!!
                    .effectiveBackground as CanvasBackground.Gradient
            assertEquals(3, updatedGrad.clampedColors().size)
            assertEquals("#FFFFFF", updatedGrad.clampedColors()[1])
            assertEquals(GradientDirection.HORIZONTAL, updatedGrad.direction)

            // Done exits background mode
            vm.exitBackgroundMode()
            assertFalse(vm.uiState.value.isEditingBackground)
            assertFalse(vm.uiState.value.isFocusedMode)

            // Selecting a text layer exits background mode into text editing mode
            vm.enterBackgroundMode()
            assertTrue(vm.uiState.value.isEditingBackground)
            val layer = vm.addTextLayer("OPEN")
            assertFalse(vm.uiState.value.isEditingBackground)
            assertEquals(layer.id, vm.uiState.value.selectedTextLayerId)
        }

    @Test
    fun newCanvasProtectsUnsavedAndSlideshowWork() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)

            // 1. Blank canvas resets immediately without confirmation
            assertEquals(
                NewCanvasOutcome.RESET_IMMEDIATELY,
                vm.requestNewCanvas(isCurrentSlideInSlideshow = false),
            )
            assertFalse(vm.uiState.value.showNewCanvasConfirmDialog)

            // 2. Non-blank unsaved canvas triggers confirmation dialog
            vm.startWithBackground(CanvasBackground.Solid("#FFFF00"), enterBackgroundEditor = false)
            assertEquals(
                NewCanvasOutcome.CONFIRMATION_REQUIRED,
                vm.requestNewCanvas(isCurrentSlideInSlideshow = false),
            )
            assertTrue(vm.uiState.value.showNewCanvasConfirmDialog)

            vm.dismissNewCanvasConfirmDialog()
            assertFalse(vm.uiState.value.showNewCanvasConfirmDialog)
            assertNotNull(vm.uiState.value.slide)

            // Discard & New clears canvas
            vm.requestNewCanvas(isCurrentSlideInSlideshow = false)
            vm.confirmDiscardAndNew()
            assertNull(vm.uiState.value.slide)
            assertFalse(vm.uiState.value.showNewCanvasConfirmDialog)

            // 3. Existing slideshow slide auto-saves and resets immediately
            val slide = vm.startWithBackground(CanvasBackground.Solid("#FFFFFF"), enterBackgroundEditor = false)
            assertEquals(
                NewCanvasOutcome.RESET_IMMEDIATELY,
                vm.requestNewCanvas(isCurrentSlideInSlideshow = true),
            )
            assertNull(vm.uiState.value.slide)
            assertTrue(drafts.loadDraftSlides().any { it.id == slide.id })
        }

    @Test
    fun textDoneDeselectsWithoutDeletingAndCustomPillOutlineColorsPersist() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)
            vm.startWithNewPhoto(label = "Card", sourceWidth = 552, sourceHeight = 768)

            val layer = vm.addTextLayer("HELLO")
            vm.setTextLayerStyle(layer.id, TextBoxStyle.PILL)
            vm.setTextLayerPillColorHex(layer.id, "#0000FF")
            vm.setTextLayerOutlineColorHex(layer.id, "#FFFF00")

            // Done deselects while preserving the layer
            vm.doneEditingText()
            assertNull(vm.uiState.value.selectedTextLayerId)
            val saved =
                vm.uiState.value.slide!!
                    .textLayers
                    .single()
            assertEquals("#0000FF", saved.pillColorHex)
            assertEquals("#FFFF00", saved.outlineColorHex)

            // Photo pan/zoom leaves all text layer coordinates and sizes untouched
            vm.applyTransformDelta(scaleFactor = 1.8f, panDx = 0.25f, panDy = -0.15f)
            val afterPan =
                vm.uiState.value.slide!!
                    .textLayers
                    .single()
            assertEquals(saved.x, afterPan.x, 0.0001f)
            assertEquals(saved.y, afterPan.y, 0.0001f)
            assertEquals(saved.sizeSp, afterPan.sizeSp, 0.0001f)

            // Delete removes the layer
            vm.deleteTextLayer(layer.id)
            assertTrue(
                vm.uiState.value.slide!!
                    .textLayers
                    .isEmpty(),
            )
        }

    @Test
    fun togglingOrientationPersistsPerSlideWithoutAffectingOtherSlides() =
        runTest {
            val (repo, drafts) = createDeps()
            val project = repo.createProject("Lobby Sign")
            val vm = StudioViewModel(repo, drafts)
            vm.setActiveProjectId(project.id, orientation = project.orientation)
            assertEquals(ProjectOrientation.PORTRAIT, vm.uiState.value.orientation)

            val portraitSlide = vm.startWithNewPhoto("Portrait 1", 552, 768)
            assertEquals(ProjectOrientation.PORTRAIT, portraitSlide.orientation)

            val secondSlide = vm.startWithNewPhoto("Landscape 2", 768, 552)
            vm.toggleOrientation()
            assertEquals(ProjectOrientation.LANDSCAPE_CW, vm.uiState.value.orientation)
            assertEquals(
                ProjectOrientation.LANDSCAPE_CW,
                vm.uiState.value.slide
                    ?.orientation,
            )

            vm.flipLandscapeDirection()
            assertEquals(ProjectOrientation.LANDSCAPE_CCW, vm.uiState.value.orientation)

            val reloadedSlides =
                repo
                    .loadProject(project.id)
                    ?.slides
                    ?.associateBy { it.id }
                    .orEmpty()
            assertEquals(ProjectOrientation.PORTRAIT, reloadedSlides[portraitSlide.id]?.orientation)
            assertEquals(ProjectOrientation.LANDSCAPE_CCW, reloadedSlides[secondSlide.id]?.orientation)

            vm.loadSlide(project.id, reloadedSlides[portraitSlide.id]!!)
            assertEquals(ProjectOrientation.PORTRAIT, vm.uiState.value.orientation)

            vm.loadSlide(project.id, reloadedSlides[secondSlide.id]!!)
            assertEquals(ProjectOrientation.LANDSCAPE_CCW, vm.uiState.value.orientation)
        }

    @Test
    fun imageAndShapeOverlaysSupportSelectionTransformsColorsReorderingAndDelete() =
        runTest {
            val (repo, drafts) = createDeps()
            val project = repo.createProject("Poster")
            val vm = StudioViewModel(repo, drafts)
            vm.setActiveProjectId(project.id)
            vm.startWithBackground(CanvasBackground.Solid("#FFFFFF"), enterBackgroundEditor = false)

            // Add shape (z=0), image overlay (z=1), and text (z=2)
            val shape = vm.addShapeLayer(ShapeType.ROUNDED_RECT)
            assertEquals(shape.id, vm.uiState.value.selectedShapeLayerId)
            assertTrue(vm.uiState.value.isFocusedMode)

            vm.setShapeFillColorHex(shape.id, "#FF0000")
            vm.setShapeStrokeColorHex(shape.id, null)
            vm.setShapeStrokeWidthDp(shape.id, 10f)
            vm.moveShapeLayer(shape.id, 0.1f, -0.05f)
            vm.scaleShapeLayer(shape.id, 1.2f)
            vm.rotateShapeLayer(shape.id, 3f) // Snaps to 0°
            assertEquals(
                0f,
                vm.uiState.value.selectedShapeLayer!!
                    .rotationDeg,
                0.001f,
            )

            val img = vm.addImageLayer("overlay-logo.png")
            assertEquals(img.id, vm.uiState.value.selectedImageLayerId)
            assertNull(vm.uiState.value.selectedShapeLayerId)

            val text = vm.addTextLayer("SALE")
            assertEquals(text.id, vm.uiState.value.selectedTextLayerId)
            assertNull(vm.uiState.value.selectedImageLayerId)

            // Unified z-order: shape(0), img(1), text(2) -> bring shape forward twice -> img(0), text(1), shape(2)
            vm.bringOverlayForward(shape.id)
            vm.bringOverlayForward(shape.id)
            assertEquals(
                listOf(img.id, text.id, shape.id),
                vm.uiState.value.slide!!
                    .orderedOverlays()
                    .map { it.id },
            )

            vm.sendOverlayBackward(shape.id)
            assertEquals(
                listOf(img.id, shape.id, text.id),
                vm.uiState.value.slide!!
                    .orderedOverlays()
                    .map { it.id },
            )

            // Transform image overlay and verify background stays intact
            vm.moveImageLayer(img.id, -0.1f, 0.2f)
            vm.scaleImageLayer(img.id, 1.5f)
            vm.rotateImageLayer(img.id, 25f)
            val movedImg =
                vm.uiState.value.slide!!
                    .imageLayers
                    .single()
            assertEquals(0.4f, movedImg.x, 0.001f)
            assertEquals(0.7f, movedImg.y, 0.001f)
            assertEquals(0.6f, movedImg.scale, 0.001f)
            assertEquals(25f, movedImg.rotationDeg, 0.001f)

            vm.resetImageLayerTransform(img.id)
            val resetImg =
                vm.uiState.value.slide!!
                    .imageLayers
                    .single()
            assertEquals(0.4f, resetImg.scale, 0.001f)
            assertEquals(0f, resetImg.rotationDeg, 0.001f)

            // Done exits focused mode without deleting overlays
            vm.doneEditingText()
            assertFalse(vm.uiState.value.isFocusedMode)
            assertEquals(
                1,
                vm.uiState.value.slide!!
                    .imageLayers.size,
            )
            assertEquals(
                1,
                vm.uiState.value.slide!!
                    .shapeLayers.size,
            )

            // Delete overlays keeps background intact
            assertEquals("overlay-logo.png", vm.deleteImageLayer(img.id))
            vm.deleteShapeLayer(shape.id)
            assertTrue(
                vm.uiState.value.slide!!
                    .imageLayers
                    .isEmpty(),
            )
            assertTrue(
                vm.uiState.value.slide!!
                    .shapeLayers
                    .isEmpty(),
            )
            assertEquals(
                CanvasBackground.Solid("#FFFFFF"),
                vm.uiState.value.slide!!
                    .effectiveBackground,
            )
        }

    @Test
    fun replaceBackgroundPhotoPreservesOverlaysOrientationAndSlideIdentity() =
        runTest {
            val (repo, drafts) = createDeps()
            val project = repo.createProject("Slideshow Deck")
            val vm = StudioViewModel(repo, drafts)
            vm.setActiveProjectId(project.id)

            val original = vm.startWithNewPhoto(label = "Cover Slide", sourceWidth = 800, sourceHeight = 1200)
            vm.toggleOrientation()
            vm.applyTransformDelta(scaleFactor = 2.0f, panDx = 0.2f, panDy = -0.1f)
            vm.rotate90()
            vm.selectPreset(ProcessingPreset.ADAPTIVE_ATKINSON)
            val text = vm.addTextLayer("WELCOME")
            val shape = vm.addShapeLayer(ShapeType.ROUNDED_RECT)
            val img = vm.addImageLayer("overlay-badge.png")
            vm.enterBackgroundMode()

            val replaced =
                vm.replaceBackgroundPhoto(
                    sourceWidth = 1600,
                    sourceHeight = 1000,
                )

            assertEquals(original.id, replaced.id)
            assertEquals("Cover Slide", replaced.label)
            assertEquals(original.sourceFile, replaced.sourceFile)
            assertEquals(original.thumbFile, replaced.thumbFile)
            assertEquals(1600, replaced.sourceWidth)
            assertEquals(1000, replaced.sourceHeight)
            assertEquals(CanvasBackground.Photo, replaced.effectiveBackground)
            assertEquals(ProjectOrientation.LANDSCAPE_CW, replaced.orientation)
            // Framing transform resets for the new photo while preset/adjustments are preserved
            assertEquals(1f, replaced.transform.scale, 0.001f)
            assertEquals(0, replaced.transform.rotationDegrees)
            assertEquals(ProcessingPreset.ADAPTIVE_ATKINSON, replaced.adjustments.preset)
            // All overlays remain intact
            assertEquals(listOf(text.id), replaced.textLayers.map { it.id })
            assertEquals(listOf(shape.id), replaced.shapeLayers.map { it.id })
            assertEquals(listOf(img.id), replaced.imageLayers.map { it.id })
            // Stays in background editing mode if it was already open
            assertTrue(vm.uiState.value.isEditingBackground)

            // Persisted in place without duplicating slides in the project
            val loaded = requireNotNull(repo.loadProject(project.id))
            assertEquals(1, loaded.slides.size)
            val persisted = loaded.slides.single()
            assertEquals(original.id, persisted.id)
            assertEquals(1, persisted.textLayers.size)
            assertEquals(1, persisted.shapeLayers.size)
            assertEquals(1, persisted.imageLayers.size)
        }

    @Test
    fun replaceBackgroundPhotoOnSignboardSwitchesToPhotoPresetWhileKeepingOverlays() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)

            val signboard = vm.startWithBackground(CanvasBackground.Solid("#FFFFFF"), enterBackgroundEditor = false)
            val text = vm.addTextLayer("MENU")
            val shape = vm.addShapeLayer(ShapeType.CIRCLE)

            val replaced = vm.replaceBackgroundPhoto(sourceWidth = 1200, sourceHeight = 900)

            assertEquals(signboard.id, replaced.id)
            assertEquals(CanvasBackground.Photo, replaced.effectiveBackground)
            assertEquals(ProcessingPreset.PHOTO_CALIBRATED, replaced.adjustments.preset)
            assertEquals(listOf(text.id), replaced.textLayers.map { it.id })
            assertEquals(listOf(shape.id), replaced.shapeLayers.map { it.id })
        }

    @Test
    fun startWithGradientEnablesDitheringAndResetTuneRestoresPresetDefaults() =
        runTest {
            val (repo, drafts) = createDeps()
            val vm = StudioViewModel(repo, drafts)

            val gradSlide = vm.startWithBackground(CanvasBackground.Gradient())
            assertEquals(DitherAlgorithm.FLOYD_STEINBERG, gradSlide.adjustments.dither)

            vm.selectPreset(ProcessingPreset.PHOTO_CALIBRATED)
            vm.updateBrightness(0.8f)
            vm.updateContrast(1.5f)
            vm.updateSaturation(0.3f)
            vm.resetTune()
            val adj = requireNotNull(vm.uiState.value.slide).adjustments
            assertEquals(ProcessingPreset.PHOTO_CALIBRATED.brightness, adj.brightness, 0.001f)
            assertEquals(ProcessingPreset.PHOTO_CALIBRATED.contrast, adj.contrast, 0.001f)
            assertEquals(ProcessingPreset.PHOTO_CALIBRATED.saturation, adj.saturation, 0.001f)
        }

    @Test
    fun applyTransformDeltaPersistsFramingAndScalesExistingPan() =
        runTest {
            val (repo, drafts) = createDeps()
            val project = repo.createProject("Trip")
            val vm = StudioViewModel(repo, drafts)
            vm.setActiveProjectId(project.id)
            vm.startWithNewPhoto("Photo", 1000, 1000)

            vm.applyTransformDelta(scaleFactor = 1f, panDx = 0.2f, panDy = -0.1f)
            vm.applyTransformDelta(scaleFactor = 2f, panDx = 0f, panDy = 0f)

            val persisted = requireNotNull(repo.loadProject(project.id)).slides.single()
            assertEquals(2f, persisted.transform.scale, 0.001f)
            assertEquals(0.4f, persisted.transform.offsetX, 0.001f)
            assertEquals(-0.2f, persisted.transform.offsetY, 0.001f)
        }
}
