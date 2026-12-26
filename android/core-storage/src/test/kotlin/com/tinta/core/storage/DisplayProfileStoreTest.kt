package com.tinta.core.storage

import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.TargetDeviceSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DisplayProfileStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun firstRunReportsNoDisplayAndHandlesCorruptFileCleanly() {
        val root = tempFolder.newFolder("empty")
        val store = DisplayProfileStore(root)

        assertFalse(store.hasAnyDisplay())
        assertTrue(store.listDisplays().isEmpty())
        assertNull(store.getActiveDisplay())

        File(root, DisplayProfileStore.DISPLAYS_FILE_NAME).writeText("{corrupt json")
        assertFalse(store.hasAnyDisplay())
        assertTrue(store.listDisplays().isEmpty())
        assertNull(store.getActiveDisplay())
    }

    @Test
    fun upsertRenameUpdateAndActiveSwitchingPersistAtomically() {
        val root = tempFolder.newFolder("displays")
        val store = DisplayProfileStore(root)

        val desk =
            DisplayProfile(
                id = "AA:BB:CC:DD:EE:01",
                bleAddress = "AA:BB:CC:DD:EE:01",
                nickname = "Desk",
                spec = TargetDeviceSpec(),
            )
        val wall =
            DisplayProfile(
                id = "AA:BB:CC:DD:EE:02",
                bleAddress = "AA:BB:CC:DD:EE:02",
                nickname = "Wall",
                spec = TargetDeviceSpec(),
            )

        store.upsertDisplay(desk)
        assertTrue(store.hasAnyDisplay())
        assertEquals(desk.id, store.getActiveDisplay()?.id)

        store.upsertDisplay(wall)
        assertEquals(2, store.listDisplays().size)
        assertEquals(desk.id, store.getActiveDisplay()?.id)

        val switched = store.setActiveDisplay(wall.id)
        assertNotNull(switched)
        assertEquals(wall.id, store.getActiveDisplay()?.id)

        val renamed = store.renameDisplay(wall.id, "  Entryway Frame  ")
        assertEquals("Entryway Frame", renamed?.nickname)

        val updatedTelemetry = store.updateBatteryAndStored(wall.id, battery = 84, stored = 5)
        assertEquals(84, updatedTelemetry?.lastBatteryPercent)
        assertEquals(5, updatedTelemetry?.lastStoredCount)

        // Reload via fresh instance to confirm disk persistence.
        val reloaded = DisplayProfileStore(root)
        assertEquals(wall.id, reloaded.getActiveDisplay()?.id)
        assertEquals("Entryway Frame", reloaded.getActiveDisplay()?.nickname)
        assertEquals(84, reloaded.getActiveDisplay()?.lastBatteryPercent)
        assertEquals(5, reloaded.getActiveDisplay()?.lastStoredCount)

        assertTrue(reloaded.removeDisplay(wall.id))
        assertEquals(desk.id, reloaded.getActiveDisplay()?.id)

        val cleared = reloaded.renameDisplay(desk.id, "   ")
        assertEquals("", cleared?.nickname)
        assertEquals("AA:BB:CC:DD:EE:01", cleared?.displayIdentity()?.primaryTitle)
        assertEquals("DD:EE:01", cleared?.displayIdentity()?.pillTitle)

        // Per-display mounting orientation persistence
        reloaded.updateUploadOrientation(desk.id, ProjectOrientation.PORTRAIT_UPSIDE_DOWN)
        reloaded.updateUploadOrientation(desk.id, ProjectOrientation.LANDSCAPE_CCW)
        val persisted = DisplayProfileStore(root).getActiveDisplay()
        assertEquals(
            ProjectOrientation.PORTRAIT_UPSIDE_DOWN,
            persisted?.preferredUploadOrientation(ProjectOrientation.PORTRAIT),
        )
        assertEquals(
            ProjectOrientation.LANDSCAPE_CCW,
            persisted?.preferredUploadOrientation(ProjectOrientation.LANDSCAPE_CW),
        )
    }
}
