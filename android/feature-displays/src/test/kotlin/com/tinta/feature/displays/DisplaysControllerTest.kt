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

    @Test
    fun newlyConnectedDisplayDefaultsToMacFirstAndSupportsRenameAndClear() {
        val store = DisplayProfileStore(tempFolder.newFolder("tinta"))
        val controller = DisplaysController(store)

        val saved =
            controller.saveConnectedDisplay(
                device = DiscoveredBleDevice(address = "aa:bb:cc:dd:45:28", name = "inkcard-A0-6", rssi = -61),
                nickname = null,
            )
        assertEquals("", saved.nickname)
        assertEquals("AA:BB:CC:DD:45:28", saved.displayIdentity().primaryTitle)
        assertEquals("DD:45:28", saved.displayIdentity().pillTitle)
        assertFalse(saved.displayIdentity().hasCustomLabel)

        controller.renameDisplay(saved.id, "Reception")
        val renamed = requireNotNull(controller.uiState.value.activeDisplay)
        assertEquals("Reception", renamed.displayIdentity().primaryTitle)
        assertEquals("Reception", renamed.displayIdentity().pillTitle)
        assertTrue(renamed.displayIdentity().hasCustomLabel)

        controller.renameDisplay(saved.id, "")
        val cleared = requireNotNull(controller.uiState.value.activeDisplay)
        assertEquals("AA:BB:CC:DD:45:28", cleared.displayIdentity().primaryTitle)
        assertEquals("DD:45:28", cleared.displayIdentity().pillTitle)
        assertFalse(cleared.displayIdentity().hasCustomLabel)
    }

    @Test
    fun selectActiveDisplayClearsStaleConnectionStatusMessage() {
        val store = DisplayProfileStore(tempFolder.newFolder("tinta"))
        val controller = DisplaysController(store)

        val left =
            controller.saveConnectedDisplay(
                device = DiscoveredBleDevice(address = "F2:60:31:32:46:17", name = "inkcard-L", rssi = -55),
                nickname = "Left",
            )
        controller.saveConnectedDisplay(
            device = DiscoveredBleDevice(address = "F2:60:31:32:45:28", name = "inkcard-R", rssi = -58),
            nickname = "Right",
        )
        assertEquals("Connected to Right", controller.uiState.value.statusMessage)

        controller.selectActiveDisplay(left.id)
        val active = controller.uiState.value.activeDisplay
        assertEquals(left.id, active?.id)
        assertFalse(controller.uiState.value.isConnected)
        assertNull(controller.uiState.value.statusMessage)
        assertNull(controller.uiState.value.errorMessage)
    }

    @Test
    fun saveConnectedDisplayDeduplicatesCaseInsensitiveMacAndRemoveClearsActiveStatus() {
        val store = DisplayProfileStore(tempFolder.newFolder("tinta-mac"))
        val controller = DisplaysController(store)

        val first =
            controller.saveConnectedDisplay(
                device = DiscoveredBleDevice(address = "aa:bb:cc:dd:45:28", name = "inkcard-A0-6", rssi = -55),
                nickname = "Desk",
            )
        val reconnected =
            controller.saveConnectedDisplay(
                device = DiscoveredBleDevice(address = "AA:BB:CC:DD:45:28", name = "inkcard-A0-6", rssi = -50),
                nickname = null,
            )
        assertEquals(first.id, reconnected.id)
        assertEquals(1, controller.uiState.value.savedDisplays.size)
        assertTrue(controller.uiState.value.isConnected)

        controller.removeDisplay(first.id)
        assertFalse(controller.uiState.value.isConnected)
        assertNull(controller.uiState.value.statusMessage)
        assertTrue(
            controller.uiState.value.savedDisplays
                .isEmpty(),
        )
    }
}
