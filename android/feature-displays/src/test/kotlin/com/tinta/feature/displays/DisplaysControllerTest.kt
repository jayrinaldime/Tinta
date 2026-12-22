package com.tinta.feature.displays

import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.storage.DisplayProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DisplaysControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun offlineFallbackMarksHasAnyDisplayTrue() {
        val store = DisplayProfileStore(tempFolder.newFolder("tinta"))
        val controller = DisplaysController(store)
        assertFalse(controller.uiState.value.hasAnyDisplay)

        val fallback = controller.addOfflineDefaultDisplay("Desk Offline")
        assertTrue(controller.uiState.value.hasAnyDisplay)
        assertEquals("Desk Offline", fallback.nickname)
        assertNull(fallback.bleAddress)
        assertEquals(552, fallback.spec.width)
        assertEquals(768, fallback.spec.height)
    }

    @Test
    fun saveConnectedDisplayUpdatesBatteryAndStoredCount() {
        val store = DisplayProfileStore(tempFolder.newFolder("tinta"))
        val controller = DisplaysController(store)

        val saved =
            controller.saveConnectedDisplay(
                device = DiscoveredBleDevice(address = "AA:BB:CC:DD:EE:FF", name = "inkcard-01", rssi = -58),
                nickname = "Living Room",
                batteryPercent = 82,
                storedCount = 4,
            )

        assertTrue(controller.uiState.value.isConnected)
        assertEquals("Living Room", saved.nickname)
        assertEquals(82, saved.lastBatteryPercent)
        assertEquals(4, saved.lastStoredCount)
        assertNotNull(store.getActiveDisplay())
    }
}
