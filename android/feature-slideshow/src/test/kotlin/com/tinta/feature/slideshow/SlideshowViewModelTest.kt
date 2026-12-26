package com.tinta.feature.slideshow

import com.tinta.core.model.MAX_SWITCH_INTERVAL_SEC
import com.tinta.core.model.MIN_SWITCH_INTERVAL_SEC
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.storage.ProjectRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SlideshowViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun makeSlides(count: Int): List<SlideItem> =
        (1..count).map { index ->
            SlideItem(
                id = "slide-$index",
                label = "Photo $index",
                sourceWidth = 552,
                sourceHeight = 768,
            )
        }

    @Test
    fun `drag reorder promotes standby slide into active top 6 without changing UUIDs`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects"))
        val project = repo.createProject("Desk Frame")
        val slides = makeSlides(8)
        slides.forEach { repo.saveSlide(project.id, it) }

        val vm = SlideshowViewModel(projectRepository = repo)
        vm.refreshFromStorage(project.id)

        assertEquals(6, vm.uiState.value.activeCount)
        assertEquals(2, vm.uiState.value.standbySlides.size)
        assertTrue(vm.uiState.value.hasStandby)

        // Drag slot 08 (index 7, Standby) into slot 02 (index 1, Active)
        vm.moveSlide(fromIndex = 7, toIndex = 1)

        val state = vm.uiState.value
        assertEquals(
            listOf("slide-1", "slide-8", "slide-2", "slide-3", "slide-4", "slide-5"),
            state.activeSlides.map { it.id },
        )
        assertEquals(
            listOf("slide-6", "slide-7"),
            state.standbySlides.map { it.id },
        )

        // Persisted slideshow.json matches exact UUID order
        val reloaded = repo.loadProject(project.id)!!
        assertEquals(
            listOf("slide-1", "slide-8", "slide-2", "slide-3", "slide-4", "slide-5", "slide-6", "slide-7"),
            reloaded.slideshow.slideOrder,
        )
    }

    @Test
    fun `interval clamping enforces 30s minimum and 65535s maximum`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-interval"))
        val project = repo.createProject("Living Room")
        val vm = SlideshowViewModel(projectRepository = repo)
        vm.loadQueue(
            projectId = project.id,
            slides = makeSlides(2),
            slideshow = SlideshowConfig(switchIntervalSec = 1_800, slideOrder = listOf("slide-1", "slide-2")),
        )

        vm.setCustomIntervalHms(hours = 0, minutes = 0, seconds = 5)
        assertEquals(MIN_SWITCH_INTERVAL_SEC, vm.uiState.value.switchIntervalSec)
        assertTrue(vm.uiState.value.isCustomIntervalSelected)

        vm.setCustomIntervalHms(hours = 23, minutes = 59, seconds = 59)
        assertEquals(MAX_SWITCH_INTERVAL_SEC, vm.uiState.value.switchIntervalSec)
        assertEquals(MAX_SWITCH_INTERVAL_SEC, repo.loadProject(project.id)!!.slideshow.switchIntervalSec)

        vm.setPresetInterval(300)
        assertEquals(300, vm.uiState.value.switchIntervalSec)
        assertFalse(vm.uiState.value.isCustomIntervalSelected)
    }

    @Test
    fun `deleting a slide removes it from queue and storage`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-delete"))
        val project = repo.createProject("Kitchen")
        val slides = makeSlides(7)
        slides.forEach { repo.saveSlide(project.id, it) }

        val vm = SlideshowViewModel(projectRepository = repo)
        vm.refreshFromStorage(project.id)
        assertTrue(vm.uiState.value.hasStandby)

        vm.deleteSlide("slide-2")

        assertEquals(6, vm.uiState.value.totalCount)
        assertFalse(vm.uiState.value.hasStandby)
        assertEquals(
            listOf("slide-1", "slide-3", "slide-4", "slide-5", "slide-6", "slide-7"),
            repo.loadProject(project.id)!!.slideshow.slideOrder,
        )
    }

    @Test
    fun `duplicating a slide inserts an independent copy right after the original`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-duplicate"))
        val project = repo.createProject("Memes")
        val slides = makeSlides(3)
        slides.forEach { repo.saveSlide(project.id, it) }

        val vm = SlideshowViewModel(projectRepository = repo)
        vm.refreshFromStorage(project.id)

        val copy = vm.duplicateSlide("slide-2")
        assertTrue(copy != null)
        val copyId = copy!!.id
        assertTrue(copyId != "slide-2")
        assertEquals(4, vm.uiState.value.totalCount)
        val expectedOrder = listOf("slide-1", "slide-2", copyId, "slide-3")
        assertEquals(
            expectedOrder,
            vm.uiState.value.slides
                .map { it.id },
        )
        assertEquals(expectedOrder, repo.loadProject(project.id)!!.slideshow.slideOrder)
    }

    @Test
    fun `formatDurationShort renders human friendly intervals`() {
        assertEquals("30s", SwitchIntervalPresets.formatDurationShort(30))
        assertEquals("5m", SwitchIntervalPresets.formatDurationShort(300))
        assertEquals("30m", SwitchIntervalPresets.formatDurationShort(1_800))
        assertEquals("1h", SwitchIntervalPresets.formatDurationShort(3_600))
        assertEquals("18h 12m 15s", SwitchIntervalPresets.formatDurationShort(MAX_SWITCH_INTERVAL_SEC))
    }

    @Test
    fun `deleting slide in unnamed draft mode cleans up draft files`() {
        val repo = ProjectRepository(tempFolder.newFolder("projects-draft-del"))
        val draft =
            com.tinta.core.storage
                .DraftManager(tempFolder.newFolder("draft-del"), repo)
        val slide = SlideItem(id = "draft-1", label = "Draft", sourceWidth = 552, sourceHeight = 768)
        draft.saveDraftSlide(slide)

        val vm = SlideshowViewModel(projectRepository = repo, draftManager = draft)
        vm.refreshFromStorage(null)
        assertEquals(1, vm.uiState.value.totalCount)

        vm.deleteSlide("draft-1")
        assertEquals(0, vm.uiState.value.totalCount)
        assertFalse(draft.hasUnsavedUnnamedWork())
    }
}
