package com.tinta.feature.studio

import com.tinta.core.model.ProcessingPreset
import com.tinta.core.model.TextBoxStyle
import com.tinta.core.model.TextFont
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ProjectRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}
