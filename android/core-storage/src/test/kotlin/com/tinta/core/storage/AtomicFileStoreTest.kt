package com.tinta.core.storage

import android.media.ExifInterface
import com.tinta.core.model.DisplayProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AtomicFileStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `streaming write overwrites atomically and cleans up temp file on failure`() {
        val store = AtomicFileStore()
        val dir = tempFolder.newFolder("atomic")
        val target = File(dir, "sample.txt")

        store.writeText(target, "v1")
        assertEquals("v1", store.readTextOrNull(target))

        var failed = false
        try {
            store.write(target) { out ->
                out.write("partial".toByteArray())
                throw IOException("Simulated disk full")
            }
        } catch (_: IOException) {
            failed = true
        }
        assertTrue(failed)
        // Original content remains intact and no .tmp files remain
        assertEquals("v1", store.readTextOrNull(target))
        val leftoverTmp = dir.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }
        assertTrue(leftoverTmp.isEmpty())
    }

    @Test
    fun `readTextOrNull returns null for missing file`() {
        val store = AtomicFileStore()
        assertNull(store.readTextOrNull(File(tempFolder.root, "does-not-exist.json")))
    }

    @Test
    fun `ImageDownsampleMath handles all EXIF flip orientations and rejects invalid maxLongEdge`() {
        val flipH = ImageDownsampleMath.exifTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertTrue(flipH.flipHorizontal)
        assertFalse(flipH.flipVertical)
        assertEquals(0, flipH.rotationDegrees)

        val transpose = ImageDownsampleMath.exifTransform(ExifInterface.ORIENTATION_TRANSPOSE)
        assertTrue(transpose.flipHorizontal)
        assertEquals(90, transpose.rotationDegrees)
        assertTrue(transpose.swapsAxes)

        var threw = false
        try {
            ImageDownsampleMath.calculateInSampleSize(1000, 1000, maxLongEdgePx = 0)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `DisplayProfileStore preserves corrupt backup and readSnapshot returns active display`() {
        val root = tempFolder.newFolder("displays-corrupt")
        val displaysFile = File(root, DisplayProfileStore.DISPLAYS_FILE_NAME)
        displaysFile.writeText("{ invalid json !!!")

        val store = DisplayProfileStore(root)
        val snap = store.readSnapshot()
        assertTrue(snap.displays.isEmpty())
        assertNull(snap.activeDisplay)
        assertTrue(File(root, "${DisplayProfileStore.DISPLAYS_FILE_NAME}.corrupt").isFile)

        val p1 = DisplayProfile(id = "d1", bleAddress = "AA:BB:CC:DD:EE:01", nickname = "Desk")
        store.upsertDisplay(p1)
        val after = store.readSnapshot()
        assertEquals(1, after.displays.size)
        assertEquals("d1", after.activeDisplay?.id)
    }
}
