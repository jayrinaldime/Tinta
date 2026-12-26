package com.tinta.core.storage

import com.tinta.core.model.CURRENT_SCHEMA_VERSION
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.ProjectOrientation
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class DisplayRegistry(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val activeDisplayId: String? = null,
    val displays: List<DisplayProfile> = emptyList(),
)

/**
 * Atomic snapshot of all saved display profiles and the resolved active display.
 */
data class DisplayStoreSnapshot(
    val displays: List<DisplayProfile>,
    val activeDisplay: DisplayProfile?,
)

/**
 * Pure filesystem JSON store for remembered E-Ink displays backed by `<rootDir>/displays.json`.
 */
class DisplayProfileStore(
    rootDir: File,
    private val fileStore: AtomicFileStore = AtomicFileStore(),
    private val json: Json = TintaJson,
) {
    private val file: File = File(rootDir, DISPLAYS_FILE_NAME)
    private val lock = Any()

    /**
     * Returns `true` when at least one display profile has been saved.
     * Drives First-Run Setup vs. direct Empty Studio launch.
     */
    fun hasAnyDisplay(): Boolean =
        synchronized(lock) {
            readRegistry().displays.isNotEmpty()
        }

    /**
     * Returns all saved displays and the resolved active display in a single disk read.
     */
    fun readSnapshot(): DisplayStoreSnapshot =
        synchronized(lock) {
            val registry = readRegistry()
            val active =
                registry.displays.firstOrNull { it.id == registry.activeDisplayId }
                    ?: registry.displays.firstOrNull()
            DisplayStoreSnapshot(displays = registry.displays, activeDisplay = active)
        }

    /**
     * Returns all saved display profiles in insertion order.
     */
    fun listDisplays(): List<DisplayProfile> =
        synchronized(lock) {
            readRegistry().displays
        }

    /**
     * Returns the currently active display profile, falling back to the first saved profile if the
     * stored active ID is missing or stale.
     */
    fun getActiveDisplay(): DisplayProfile? =
        synchronized(lock) {
            val registry = readRegistry()
            registry.displays.firstOrNull { it.id == registry.activeDisplayId }
                ?: registry.displays.firstOrNull()
        }

    /**
     * Sets the active display by [id] and persists the selection.
     * Returns the newly active [DisplayProfile], or `null` when [id] is `null` or not found.
     */
    fun setActiveDisplay(id: String?): DisplayProfile? =
        synchronized(lock) {
            val registry = readRegistry()
            if (id == null) {
                writeRegistry(registry.copy(activeDisplayId = null))
                return@synchronized null
            }
            val match = registry.displays.firstOrNull { it.id == id } ?: return@synchronized null
            writeRegistry(registry.copy(activeDisplayId = match.id))
            match
        }

    /**
     * Inserts a new display profile or updates an existing profile with the same [DisplayProfile.id].
     */
    fun upsertDisplay(
        profile: DisplayProfile,
        setActiveIfFirst: Boolean = true,
    ): DisplayProfile =
        synchronized(lock) {
            val registry = readRegistry()
            val index = registry.displays.indexOfFirst { it.id == profile.id }
            val updatedList =
                if (index >= 0) {
                    registry.displays.toMutableList().apply { set(index, profile) }
                } else {
                    registry.displays + profile
                }
            val hasValidActive =
                registry.activeDisplayId != null &&
                    updatedList.any { it.id == registry.activeDisplayId }
            val nextActiveId =
                when {
                    hasValidActive -> registry.activeDisplayId
                    setActiveIfFirst -> profile.id
                    else -> null
                }
            writeRegistry(
                registry.copy(
                    activeDisplayId = nextActiveId,
                    displays = updatedList,
                ),
            )
            profile
        }

    /**
     * Renames an existing display profile to [nickname]. Passing a blank string clears the custom
     * local label so the UI reverts to MAC-first display naming.
     * Returns the updated [DisplayProfile], or `null` if no display matches [id].
     */
    fun renameDisplay(
        id: String,
        nickname: String,
    ): DisplayProfile? {
        val trimmed = nickname.trim()
        return synchronized(lock) {
            updateProfile(id) { it.copy(nickname = trimmed) }
        }
    }

    /**
     * Updates cached battery percentage and stored slideshow count for display [id].
     * Returns the updated [DisplayProfile], or `null` if no display matches [id].
     */
    fun updateBatteryAndStored(
        id: String,
        battery: Int?,
        stored: Int?,
    ): DisplayProfile? =
        synchronized(lock) {
            updateProfile(id) {
                it.copy(
                    lastBatteryPercent = battery?.coerceIn(0, 100),
                    lastStoredCount = stored?.coerceAtLeast(0),
                )
            }
        }

    /**
     * Remembers the physical upload mounting orientation (`PORTRAIT` / `PORTRAIT_UPSIDE_DOWN`, or
     * `LANDSCAPE_CCW` / `LANDSCAPE_CW`) for display [id].
     */
    fun updateUploadOrientation(
        id: String,
        orientation: ProjectOrientation,
    ): DisplayProfile? =
        synchronized(lock) {
            updateProfile(id) {
                if (orientation.isLandscape) {
                    it.copy(landscapeUploadOrientation = orientation)
                } else {
                    it.copy(portraitUploadOrientation = orientation)
                }
            }
        }

    /**
     * Removes the display profile matching [id]. Returns `true` if a profile was removed.
     */
    fun removeDisplay(id: String): Boolean =
        synchronized(lock) {
            val registry = readRegistry()
            val updated = registry.displays.filterNot { it.id == id }
            if (updated.size == registry.displays.size) {
                return@synchronized false
            }
            val nextActiveId =
                if (registry.activeDisplayId == id) {
                    updated.firstOrNull()?.id
                } else {
                    registry.activeDisplayId
                }
            writeRegistry(
                registry.copy(
                    activeDisplayId = nextActiveId,
                    displays = updated,
                ),
            )
            true
        }

    private fun updateProfile(
        id: String,
        transform: (DisplayProfile) -> DisplayProfile,
    ): DisplayProfile? {
        val registry = readRegistry()
        val index = registry.displays.indexOfFirst { it.id == id }
        if (index < 0) {
            return null
        }
        val updatedProfile = transform(registry.displays[index])
        val updatedList = registry.displays.toMutableList().apply { set(index, updatedProfile) }
        writeRegistry(registry.copy(displays = updatedList))
        return updatedProfile
    }

    private fun readRegistry(): DisplayRegistry {
        if (!file.isFile) return DisplayRegistry()
        val raw = fileStore.readTextOrNull(file) ?: return DisplayRegistry()
        return try {
            json.decodeFromString(DisplayRegistry.serializer(), raw)
        } catch (_: SerializationException) {
            preserveCorruptRegistryBackup()
            DisplayRegistry()
        } catch (_: IllegalArgumentException) {
            preserveCorruptRegistryBackup()
            DisplayRegistry()
        }
    }

    private fun preserveCorruptRegistryBackup() {
        runCatching {
            val backup = File(file.parentFile, "$DISPLAYS_FILE_NAME.corrupt")
            file.copyTo(backup, overwrite = true)
        }
    }

    private fun writeRegistry(registry: DisplayRegistry) {
        val encoded = json.encodeToString(DisplayRegistry.serializer(), registry)
        fileStore.writeText(file, encoded)
    }

    companion object {
        const val DISPLAYS_FILE_NAME: String = "displays.json"
    }
}
