package tinta.jayrinaldi.me

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.tinta.core.ble.BleDiagnosticsBuffer
import com.tinta.core.ble.transport.AndroidBleScanner
import com.tinta.core.storage.DisplayProfileStore
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ImageCopier
import com.tinta.core.storage.ProjectRepository
import com.tinta.feature.displays.DisplaysController
import java.io.File

/**
 * Application-scoped dependency container so repositories, stores, and BLE controllers survive
 * Activity configuration changes cleanly without recreating state inside Compose `remember`.
 */
class TintaAppContainer(
    appContext: Context,
) {
    val displayStore: DisplayProfileStore = DisplayProfileStore(File(appContext.filesDir, "tinta"))
    val projectRepository: ProjectRepository = ProjectRepository(File(appContext.filesDir, "tinta/projects"))
    val appPrefs: SharedPreferences = appContext.getSharedPreferences("tinta_prefs", Context.MODE_PRIVATE)
    val draftManager: DraftManager =
        DraftManager(
            draftDir = File(appContext.cacheDir, "draft"),
            projectRepository = projectRepository,
        )
    val imageCopier: ImageCopier = ImageCopier(appContext.contentResolver)
    val diagnostics: BleDiagnosticsBuffer = BleDiagnosticsBuffer()
    val scanner: AndroidBleScanner = AndroidBleScanner(appContext, diagnostics)
    val displaysController: DisplaysController = DisplaysController(displayStore)
}

class TintaApplication : Application() {
    lateinit var container: TintaAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = TintaAppContainer(applicationContext)
    }
}
