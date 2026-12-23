package tinta.jayrinaldi.me

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.scale
import com.tinta.core.ble.BleDiagnosticsBuffer
import com.tinta.core.ble.BleTransportFactory
import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.ble.InkCardProtocol
import com.tinta.core.ble.MultiDisplayUploadCoordinator
import com.tinta.core.ble.UploadPayload
import com.tinta.core.ble.service.BleUploadRequest
import com.tinta.core.ble.service.BleUploadService
import com.tinta.core.ble.transport.AndroidBleScanner
import com.tinta.core.ble.transport.AndroidBleTransport
import com.tinta.core.eink.ColumnMajorPacker
import com.tinta.core.eink.EInkDitherer
import com.tinta.core.eink.EInkPalette
import com.tinta.core.eink.TestCardGenerator
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import com.tinta.core.model.activeSlidesForUpload
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.DisplayProfileStore
import com.tinta.core.storage.DraftManager
import com.tinta.core.storage.ImageCopier
import com.tinta.core.storage.ProjectRepository
import com.tinta.core.storage.ProjectSummary
import com.tinta.feature.displays.DisplayPill
import com.tinta.feature.displays.DisplaysBottomSheet
import com.tinta.feature.displays.DisplaysController
import com.tinta.feature.displays.FirstRunDisplayScreen
import com.tinta.feature.slideshow.SlideshowScreen
import com.tinta.feature.slideshow.SlideshowViewModel
import com.tinta.feature.studio.EInkPreviewRenderer
import com.tinta.feature.studio.NewCanvasOutcome
import com.tinta.feature.studio.RenderedEInkResult
import com.tinta.feature.studio.StudioScreen
import com.tinta.feature.studio.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tinta.jayrinaldi.me.intents.IncomingShareRequest
import tinta.jayrinaldi.me.intents.ShareIntentRouter
import tinta.jayrinaldi.me.permissions.BlePermissionCoordinator
import tinta.jayrinaldi.me.ui.KeepScreenOnEffect
import tinta.jayrinaldi.me.ui.LeaveUnnamedProjectDialog
import tinta.jayrinaldi.me.ui.ProjectNameDialog
import tinta.jayrinaldi.me.ui.ReviewAndUploadSheet
import tinta.jayrinaldi.me.ui.SavedProjectsSheet
import tinta.jayrinaldi.me.ui.SplashOverlay
import tinta.jayrinaldi.me.ui.TintaBottomNavBar
import tinta.jayrinaldi.me.ui.TintaTab
import tinta.jayrinaldi.me.ui.theme.ThemeMode
import tinta.jayrinaldi.me.ui.theme.TintaTheme
import java.io.File
import java.io.FileOutputStream
import android.graphics.Color as AndroidColor

private enum class UploadMode {
    SINGLE_STUDIO,
    SLIDESHOW_QUEUE,
}

class MainActivity : ComponentActivity() {
    private val pendingShareRequest = MutableStateFlow<IncomingShareRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        handleIncomingIntent(intent)
        setContent {
            val prefs = remember { getSharedPreferences("tinta_prefs", Context.MODE_PRIVATE) }
            var themeMode by
                remember {
                    mutableStateOf(ThemeMode.fromStorageKey(prefs.getString("theme_mode", null)))
                }
            val useDark =
                when (themeMode) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }
            SideEffect {
                val barStyle =
                    if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            TintaTheme(themeMode = themeMode) {
                val shareRequest by pendingShareRequest.collectAsState()
                TintaAppShell(
                    pendingShare = shareRequest,
                    onShareHandled = { pendingShareRequest.value = null },
                    themeMode = themeMode,
                    onSelectThemeMode = { next ->
                        themeMode = next
                        prefs.edit().putString("theme_mode", next.storageKey).apply()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val parsed = ShareIntentRouter.parse(intent) ?: return
        pendingShareRequest.value = parsed
    }
}

@Composable
private fun TintaAppShell(
    pendingShare: IncomingShareRequest?,
    onShareHandled: () -> Unit,
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val displayStore = remember { DisplayProfileStore(File(context.filesDir, "tinta")) }
    val projectRepository = remember { ProjectRepository(File(context.filesDir, "tinta/projects")) }
    val appPrefs = remember { context.getSharedPreferences("tinta_prefs", Context.MODE_PRIVATE) }
    val draftManager =
        remember {
            DraftManager(
                draftDir = File(context.cacheDir, "draft"),
                projectRepository = projectRepository,
            )
        }
    val imageCopier = remember { ImageCopier(context.contentResolver) }
    val diagnostics = remember { BleDiagnosticsBuffer() }
    val scanner = remember { AndroidBleScanner(context, diagnostics) }
    val displaysController = remember { DisplaysController(displayStore) }
    val studioViewModel = remember { StudioViewModel(projectRepository, draftManager) }
    val slideshowViewModel = remember { SlideshowViewModel(projectRepository, draftManager) }

    val displaysState by displaysController.uiState.collectAsState()
    val studioState by studioViewModel.uiState.collectAsState()
    val slideshowState by slideshowViewModel.uiState.collectAsState()
    val serviceUploadState by BleUploadService.uploadState.collectAsState()
    val diagEntries by diagnostics.entries.collectAsState()

    var showSplash by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableStateOf(TintaTab.STUDIO) }
    var showDisplaysSheet by remember { mutableStateOf(false) }
    var showProjectsSheet by remember { mutableStateOf(false) }
    var uploadMode by remember { mutableStateOf<UploadMode?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var isUploading by remember { mutableStateOf(false) }
    var hasBlePermission by remember { mutableStateOf(BlePermissionCoordinator.hasBlePermissions(context)) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedResult by remember { mutableStateOf<RenderedEInkResult?>(null) }

    var activeProjectName by remember { mutableStateOf<String?>(null) }
    var savedProjects by remember { mutableStateOf(projectRepository.listProjects()) }
    val queueThumbnails = remember { mutableStateMapOf<String, Bitmap>() }
    val projectThumbStrips = remember { mutableStateMapOf<String, List<Bitmap>>() }

    // Unnamed-draft guard state
    var pendingActionAfterGuard by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNameDraftForGuard by remember { mutableStateOf(false) }

    val isServiceBusy =
        serviceUploadState is UploadState.Preparing ||
            serviceUploadState is UploadState.Connecting ||
            serviceUploadState is UploadState.Uploading ||
            serviceUploadState is UploadState.Refreshing
    KeepScreenOnEffect(keepAwake = isUploading || isServiceBusy)

    fun activeSlidesDir(projectId: String?): File =
        if (projectId != null) {
            projectRepository.slidesDir(projectId)
        } else {
            draftManager.slidesDir()
        }

    fun writeThumbnailFile(
        bitmap: Bitmap,
        dest: File,
    ) {
        runCatching {
            dest.parentFile?.mkdirs()
            val targetW = 160
            val targetH = ((bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)) * targetW).toInt().coerceAtLeast(1)
            val scaled = bitmap.scale(targetW, targetH, filter = true)
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun refreshProjectsList() {
        val list = projectRepository.listProjects()
        savedProjects = list
        scope.launch {
            val strips =
                withContext(Dispatchers.IO) {
                    buildMap<String, List<Bitmap>> {
                        list.forEach { summary ->
                            val loaded = projectRepository.loadProject(summary.metadata.id) ?: return@forEach
                            val bitmaps =
                                loaded.slides.take(5).mapNotNull { slide ->
                                    val thumb = projectRepository.slideThumbFile(summary.metadata.id, slide)
                                    if (thumb.isFile) BitmapFactory.decodeFile(thumb.absolutePath) else null
                                }
                            put(summary.metadata.id, bitmaps)
                        }
                    }
                }
            projectThumbStrips.clear()
            projectThumbStrips.putAll(strips)
        }
    }

    fun refreshQueueThumbnails(projectId: String?) {
        val slides = slideshowViewModel.uiState.value.slides
        val dir = activeSlidesDir(projectId)
        scope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    buildMap<String, Bitmap> {
                        slides.forEach { slide ->
                            val thumbFile = File(dir, slide.thumbFile)
                            val bmp =
                                if (thumbFile.isFile) {
                                    BitmapFactory.decodeFile(thumbFile.absolutePath)
                                } else {
                                    val src = File(dir, slide.sourceFile)
                                    if (src.isFile) BitmapFactory.decodeFile(src.absolutePath) else null
                                }
                            if (bmp != null) put(slide.id, bmp)
                        }
                    }
                }
            queueThumbnails.clear()
            queueThumbnails.putAll(loaded)
        }
    }

    fun loadSlideIntoStudio(
        projectId: String?,
        slide: SlideItem,
    ) {
        scope.launch {
            val dir = activeSlidesDir(projectId)
            val srcFile = File(dir, slide.sourceFile)
            val decoded =
                withContext(Dispatchers.IO) {
                    if (srcFile.isFile) BitmapFactory.decodeFile(srcFile.absolutePath) else null
                }
            sourceBitmap = decoded
            studioViewModel.loadSlide(projectId, slide)
            selectedTab = TintaTab.STUDIO
        }
    }

    fun importSingleUriIntoStudio(uri: Uri) {
        scope.launch {
            val projectId = studioState.activeProjectId
            val slideId = newEntityId()
            val dir = activeSlidesDir(projectId)
            val sourceFile = File(dir, "$slideId.jpg")
            val thumbFile = File(dir, "$slideId.thumb.png")
            val copied =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val result = imageCopier.copyFromUri(uri, sourceFile)
                        val decoded = BitmapFactory.decodeFile(result.file.absolutePath)
                        if (decoded != null) {
                            writeThumbnailFile(decoded, thumbFile)
                        }
                        Triple(result, decoded, thumbFile)
                    }.getOrNull()
                }
            if (copied != null) {
                val (info, decoded, _) = copied
                if (decoded != null) {
                    sourceBitmap = decoded
                    val slide =
                        studioViewModel.startWithNewPhoto(
                            label = "Artwork",
                            sourceWidth = info.width,
                            sourceHeight = info.height,
                            slideId = slideId,
                        )
                    slideshowViewModel.upsertSlide(slide)
                    refreshQueueThumbnails(projectId)
                    selectedTab = TintaTab.STUDIO
                } else {
                    snackbarHostState.showSnackbar("Could not decode that image.")
                }
            } else {
                snackbarHostState.showSnackbar("Could not open that image.")
            }
        }
    }

    fun importMultipleUrisIntoSlideshow(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val projectId = slideshowState.activeProjectId ?: studioState.activeProjectId
            val dir = activeSlidesDir(projectId)
            val importedSlides =
                withContext(Dispatchers.IO) {
                    uris.mapIndexedNotNull { idx, uri ->
                        runCatching {
                            val slideId = newEntityId()
                            val sourceFile = File(dir, "$slideId.jpg")
                            val thumbFile = File(dir, "$slideId.thumb.png")
                            val info = imageCopier.copyFromUri(uri, sourceFile)
                            val decoded = BitmapFactory.decodeFile(info.file.absolutePath)
                            if (decoded != null) {
                                writeThumbnailFile(decoded, thumbFile)
                                decoded.recycle()
                            }
                            SlideItem(
                                id = slideId,
                                label = "Photo ${idx + 1}",
                                sourceWidth = info.width,
                                sourceHeight = info.height,
                            )
                        }.getOrNull()
                    }
                }
            if (importedSlides.isNotEmpty()) {
                importedSlides.forEach { slide ->
                    if (projectId != null) {
                        projectRepository.saveSlide(projectId, slide, addToSlideshowIfMissing = true)
                    } else {
                        draftManager.saveDraftSlide(slide)
                    }
                    slideshowViewModel.upsertSlide(slide)
                }
                refreshQueueThumbnails(projectId)
                refreshProjectsList()
                selectedTab = TintaTab.SLIDESHOW
                val countMsg =
                    if (importedSlides.size > DEFAULT_MAX_SLIDESHOW_SLOTS) {
                        "Added ${importedSlides.size} photos (top 6 active, extras in Standby)."
                    } else {
                        "Added ${importedSlides.size} photos to slideshow."
                    }
                snackbarHostState.showSnackbar(countMsg)
            } else {
                snackbarHostState.showSnackbar("Could not import those images.")
            }
        }
    }

    fun persistLastProjectId(projectId: String?) {
        appPrefs.edit().apply {
            if (projectId != null) {
                putString("last_project_id", projectId)
            } else {
                remove("last_project_id")
            }
            apply()
        }
    }

    fun openProject(summary: ProjectSummary) {
        val loaded = projectRepository.loadProject(summary.metadata.id) ?: return
        persistLastProjectId(loaded.metadata.id)
        activeProjectName = loaded.metadata.name
        slideshowViewModel.loadQueue(
            projectId = loaded.metadata.id,
            slides = loaded.slides,
            slideshow = loaded.slideshow,
            maxActiveSlots = loaded.metadata.targetDevice.maxSlideshowSlots,
        )
        refreshQueueThumbnails(loaded.metadata.id)
        val firstSlide = loaded.slides.firstOrNull()
        if (firstSlide != null) {
            loadSlideIntoStudio(loaded.metadata.id, firstSlide)
        } else {
            sourceBitmap = null
            renderedResult = null
            studioViewModel.setActiveProjectId(loaded.metadata.id)
            selectedTab = TintaTab.STUDIO
        }
        showProjectsSheet = false
    }

    fun resetToEmptyStudio() {
        persistLastProjectId(null)
        activeProjectName = null
        sourceBitmap = null
        renderedResult = null
        queueThumbnails.clear()
        studioViewModel.setActiveProjectId(null)
        slideshowViewModel.loadQueue(
            projectId = null,
            slides = emptyList(),
            slideshow = SlideshowConfig(),
        )
        selectedTab = TintaTab.STUDIO
    }

    fun guardUnnamedDraft(action: () -> Unit) {
        if (studioState.activeProjectId == null && draftManager.hasUnsavedUnnamedWork()) {
            pendingActionAfterGuard = action
        } else {
            action()
        }
    }

    // Initial load of projects, existing draft, or last opened project
    LaunchedEffect(Unit) {
        refreshProjectsList()
        if (draftManager.hasUnsavedUnnamedWork()) {
            slideshowViewModel.refreshFromStorage(null)
            refreshQueueThumbnails(null)
        } else {
            val lastId = appPrefs.getString("last_project_id", null)
            val summary =
                if (lastId != null) {
                    projectRepository.listProjects().firstOrNull { it.metadata.id == lastId }
                } else {
                    null
                }
            if (summary != null) {
                openProject(summary)
            } else if (lastId != null) {
                persistLastProjectId(null)
            }
        }
    }

    // Route incoming Share / Open-With intents on both cold & warm launches
    LaunchedEffect(pendingShare) {
        val req = pendingShare ?: return@LaunchedEffect
        onShareHandled()
        if (req.isSingle) {
            importSingleUriIntoStudio(req.uris.first())
        } else {
            importMultipleUrisIntoSlideshow(req.uris)
        }
    }

    LaunchedEffect(diagEntries) {
        displaysController.updateDiagnostics(diagEntries)
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            hasBlePermission = BlePermissionCoordinator.hasBlePermissions(context)
        }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri: Uri? ->
            if (uri != null) importSingleUriIntoStudio(uri)
        }

    val multiPhotoPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickMultipleVisualMedia(),
        ) { uris: List<Uri> ->
            if (uris.isNotEmpty()) importMultipleUrisIntoSlideshow(uris)
        }

    fun startBleScan() {
        if (!BlePermissionCoordinator.hasBlePermissions(context)) {
            permissionLauncher.launch(BlePermissionCoordinator.allRequestedPermissions())
            return
        }
        scanJob?.cancel()
        displaysController.setScanning(true)
        scanJob =
            scope.launch {
                scanner
                    .scanDevices()
                    .catch { err ->
                        displaysController.setError(err.message ?: "Bluetooth scan failed.")
                    }.collect { devices ->
                        displaysController.updateDiscoveredDevices(devices)
                    }
            }
    }

    fun connectAndSave(
        device: DiscoveredBleDevice,
        nickname: String?,
    ) {
        scanJob?.cancel()
        displaysController.setScanning(false)
        displaysController.setConnecting(true, "Connecting to ${device.name}...")
        scope.launch {
            val transport = AndroidBleTransport(context, diagnostics)
            try {
                transport.connect(device.address)
                val protocol = InkCardProtocol(transport, diagnostics = diagnostics)
                val caps = runCatching { protocol.queryCapabilities() }.getOrNull()
                displaysController.saveConnectedDisplay(
                    device = device,
                    nickname = nickname,
                    spec = TargetDeviceSpec(),
                    batteryPercent = caps?.batteryPercent,
                    storedCount = caps?.storedImages,
                )
            } catch (ex: Exception) {
                displaysController.setError(ex.message ?: "Could not connect to display.")
            } finally {
                runCatching { transport.disconnect() }
            }
        }
    }

    fun sendColorTestCard() {
        val target = displaysState.activeDisplay ?: return
        if (target.bleAddress.isNullOrBlank()) {
            displaysController.setError("Connect a display over Bluetooth first.")
            return
        }
        isUploading = true
        scope.launch {
            try {
                val packed =
                    withContext(Dispatchers.Default) {
                        val argb = TestCardGenerator.generateArgb(label = "TINTA")
                        val indices =
                            EInkDitherer.quantize(
                                argb = argb,
                                width = EInkPalette.DEFAULT_WIDTH,
                                height = EInkPalette.DEFAULT_HEIGHT,
                                palette = EInkPalette.SRGB_RGB,
                                algorithm = DitherAlgorithm.NONE,
                            )
                        ColumnMajorPacker.pack4bpp(indices, EInkPalette.DEFAULT_WIDTH, EInkPalette.DEFAULT_HEIGHT)
                    }
                val coordinator =
                    MultiDisplayUploadCoordinator(
                        transportFactory = BleTransportFactory { AndroidBleTransport(context, diagnostics) },
                        onStateChanged = { state ->
                            val msg =
                                when (state) {
                                    is UploadState.Connecting -> "Connecting to ${state.displayName}..."
                                    is UploadState.Uploading -> "Sending test card..."
                                    is UploadState.Refreshing ->
                                        state.remainingSeconds?.let { "Refreshing display (${it}s)..." }
                                            ?: "Refreshing display..."
                                    is UploadState.Completed -> state.summary
                                    is UploadState.Failed -> state.message
                                    else -> null
                                }
                            if (msg != null) {
                                displaysController.setConnecting(state is UploadState.Uploading, msg)
                            }
                        },
                    )
                val result =
                    coordinator.upload(
                        displays = listOf(target),
                        projectSpec = target.spec,
                        payload = UploadPayload.SingleImage(packed),
                    )
                result.updatedCapabilities[target.id]?.let { caps ->
                    displaysController.updateBatteryAndStored(
                        displayId = target.id,
                        batteryPercent = caps.batteryPercent,
                        storedCount = caps.storedImages,
                    )
                }
            } finally {
                isUploading = false
            }
        }
    }

    fun clearDisplay(target: DisplayProfile) {
        if (target.bleAddress.isNullOrBlank()) {
            displaysController.setError("Connect a display over Bluetooth first.")
            return
        }
        isUploading = true
        scope.launch {
            try {
                val whitePacked =
                    withContext(Dispatchers.Default) {
                        val indices = IntArray(target.spec.width * target.spec.height) { 1 }
                        ColumnMajorPacker.pack4bpp(indices, target.spec.width, target.spec.height)
                    }
                val coordinator =
                    MultiDisplayUploadCoordinator(
                        transportFactory = BleTransportFactory { AndroidBleTransport(context, diagnostics) },
                        onStateChanged = { state ->
                            val msg =
                                when (state) {
                                    is UploadState.Connecting -> "Connecting to ${state.displayName}..."
                                    is UploadState.Uploading -> "Clearing ${state.displayName}..."
                                    is UploadState.Refreshing ->
                                        state.remainingSeconds?.let { "Refreshing display (${it}s)..." }
                                            ?: "Refreshing display..."
                                    is UploadState.Completed -> state.summary
                                    is UploadState.Failed -> state.message
                                    else -> null
                                }
                            if (msg != null) {
                                displaysController.setConnecting(state is UploadState.Uploading, msg)
                            }
                        },
                    )
                val caps = coordinator.clearDisplay(target, whitePacked)
                displaysController.updateBatteryAndStored(
                    displayId = target.id,
                    batteryPercent = caps.batteryPercent,
                    storedCount = 0,
                )
                snackbarHostState.showSnackbar("Cleared ${target.nickname}.")
            } catch (ex: Exception) {
                displaysController.setError(ex.message ?: "Could not clear display.")
            } finally {
                isUploading = false
            }
        }
    }

    fun startForegroundUpload(
        mode: UploadMode,
        selectedDisplays: List<DisplayProfile>,
    ) {
        if (!BlePermissionCoordinator.hasBlePermissions(context)) {
            permissionLauncher.launch(BlePermissionCoordinator.allRequestedPermissions())
            return
        }
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        scope.launch {
            val payload =
                withContext(Dispatchers.Default) {
                    if (mode == UploadMode.SINGLE_STUDIO) {
                        val rendered = renderedResult ?: return@withContext null
                        UploadPayload.SingleImage(rendered.packForHardware(spec.width, spec.height))
                    } else {
                        val dir = activeSlidesDir(slideshowState.activeProjectId)
                        val activeSlides = slideshowState.slides.activeSlidesForUpload(spec.maxSlideshowSlots)
                        val packedList =
                            activeSlides.mapNotNull { slide ->
                                val bmp =
                                    if (slide.usesPhotoBackground) {
                                        val srcFile = File(dir, slide.sourceFile)
                                        if (!srcFile.isFile) return@mapNotNull null
                                        BitmapFactory.decodeFile(srcFile.absolutePath) ?: return@mapNotNull null
                                    } else {
                                        null
                                    }
                                val rendered =
                                    EInkPreviewRenderer.render(
                                        context = context,
                                        source = bmp,
                                        transform = slide.transform,
                                        adjustments = slide.adjustments,
                                        textLayers = slide.textLayers,
                                        background = slide.effectiveBackground,
                                        targetWidth = spec.width,
                                        targetHeight = spec.height,
                                    )
                                bmp?.recycle()
                                rendered.packForHardware(spec.width, spec.height)
                            }
                        if (packedList.isEmpty()) {
                            null
                        } else {
                            UploadPayload.Slideshow(
                                packedSlides = packedList,
                                intervalSec = slideshowState.switchIntervalSec,
                            )
                        }
                    }
                }
            if (payload == null) {
                snackbarHostState.showSnackbar("No image is ready to upload yet.")
                return@launch
            }
            val openAppIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            BleUploadService.startUpload(
                context = context,
                request =
                    BleUploadRequest(
                        displays = selectedDisplays,
                        projectSpec = spec,
                        payload = payload,
                        contentIntent = openAppIntent,
                    ),
            )
        }
    }

    // Conflated live preview loop: NEVER cancels an in-flight fast render during active
    // drag/pinch, so frames stream continuously while the user holds and moves the image.
    LaunchedEffect(Unit) {
        snapshotFlow {
            val bmp = sourceBitmap
            val slide = studioState.slide
            if (slide != null && (bmp != null || !slide.usesPhotoBackground)) bmp to slide else null
        }.filterNotNull()
            .conflate()
            .collect { (bmp, slide) ->
                val fastResult =
                    withContext(Dispatchers.Default) {
                        EInkPreviewRenderer.render(
                            context = context,
                            source = bmp,
                            transform = slide.transform,
                            adjustments = slide.adjustments,
                            textLayers = slide.textLayers,
                            background = slide.effectiveBackground,
                            previewScaleDivisor = 2,
                        )
                    }
                renderedResult = fastResult
            }
    }

    // Full-res 552x768 settle pass + JSON/thumbnail save after gestures pause.
    LaunchedEffect(
        sourceBitmap,
        studioState.slide?.background,
        studioState.slide?.transform,
        studioState.slide?.adjustments,
        studioState.slide?.textLayers,
    ) {
        val slide = studioState.slide ?: return@LaunchedEffect
        val bmp = sourceBitmap
        if (bmp == null && slide.usesPhotoBackground) return@LaunchedEffect
        delay(140L)
        studioViewModel.setRendering(true)
        val fullResult =
            withContext(Dispatchers.Default) {
                EInkPreviewRenderer.render(
                    context = context,
                    source = bmp,
                    transform = slide.transform,
                    adjustments = slide.adjustments,
                    textLayers = slide.textLayers,
                    background = slide.effectiveBackground,
                    previewScaleDivisor = 1,
                )
            }
        renderedResult = fullResult
        studioViewModel.setRendering(false)

        // Persist settled transform/edits and save updated thumbnail (only after gesture settles)
        val dir = activeSlidesDir(studioState.activeProjectId)
        withContext(Dispatchers.IO) {
            studioViewModel.saveCurrentSlideNow()
            writeThumbnailFile(fullResult.previewBitmap, File(dir, slide.thumbFile))
        }
        queueThumbnails[slide.id] = fullResult.previewBitmap
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!displaysState.hasAnyDisplay) {
            FirstRunDisplayScreen(
                uiState = displaysState,
                hasBlePermission = hasBlePermission,
                onRequestPermissions = {
                    permissionLauncher.launch(BlePermissionCoordinator.allRequestedPermissions())
                },
                onStartScan = { startBleScan() },
                onConnectDevice = { device, nickname -> connectAndSave(device, nickname) },
                onUseOfflineFallback = { displaysController.addOfflineDefaultDisplay() },
            )
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        refreshProjectsList()
                                        showProjectsSheet = true
                                    }.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = activeProjectName ?: "Tinta",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Open saved projects",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DisplayPill(
                            activeDisplay = displaysState.activeDisplay,
                            isConnected = displaysState.isConnected,
                            onClick = { showDisplaysSheet = true },
                        )
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                ) {
                    if (selectedTab == TintaTab.STUDIO) {
                        val activePreview =
                            if (studioState.showOriginal) {
                                renderedResult?.originalCroppedBitmap
                            } else {
                                renderedResult?.previewBitmap
                            }
                        StudioScreen(
                            uiState = studioState,
                            previewBitmap = activePreview,
                            backgroundOnlyBitmap = renderedResult?.backgroundOnlyBitmap,
                            textOverlayBitmap = renderedResult?.textOverlayBitmap,
                            onPickPhoto = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onStartSolid = {
                                sourceBitmap = null
                                studioViewModel.startWithBackground(CanvasBackground.Solid("#FFFFFF"))
                            },
                            onStartGradient = {
                                sourceBitmap = null
                                studioViewModel.startWithBackground(CanvasBackground.Gradient())
                            },
                            onNewCanvas = {
                                val currentSlideId = studioState.slide?.id
                                val isInSlideshow =
                                    currentSlideId != null &&
                                        slideshowState.slides.any { it.id == currentSlideId }
                                val outcome = studioViewModel.requestNewCanvas(isInSlideshow)
                                if (outcome == NewCanvasOutcome.RESET_IMMEDIATELY) {
                                    sourceBitmap = null
                                    renderedResult = null
                                    refreshProjectsList()
                                }
                            },
                            onDismissNewCanvasDialog = { studioViewModel.dismissNewCanvasConfirmDialog() },
                            onAddToSlideshowAndNew = {
                                val saved = studioViewModel.confirmAddToSlideshowAndNew()
                                if (saved != null) {
                                    slideshowViewModel.upsertSlide(saved)
                                    refreshQueueThumbnails(studioState.activeProjectId)
                                    refreshProjectsList()
                                }
                                sourceBitmap = null
                                renderedResult = null
                            },
                            onDiscardAndNew = {
                                studioViewModel.confirmDiscardAndNew()
                                sourceBitmap = null
                                renderedResult = null
                            },
                            onEnterBackgroundMode = { studioViewModel.enterBackgroundMode() },
                            onExitBackgroundMode = { studioViewModel.exitBackgroundMode() },
                            onSelectBackground = { bg -> studioViewModel.setBackground(bg) },
                            onUpdateSolidColor = { hex -> studioViewModel.updateSolidBackgroundColor(hex) },
                            onUpdateGradientStop = { idx, hex ->
                                studioViewModel.updateGradientStopColor(idx, hex)
                            },
                            onAddGradientStop = { studioViewModel.addGradientStop() },
                            onRemoveGradientStop = { idx -> studioViewModel.removeGradientStop(idx) },
                            onSelectGradientDirection = { dir -> studioViewModel.setGradientDirection(dir) },
                            onTransformDelta = { scale, dx, dy ->
                                studioViewModel.applyTransformDelta(scale, dx, dy)
                            },
                            onRotate90 = { studioViewModel.rotate90() },
                            onResetTransform = { studioViewModel.resetTransform() },
                            onToggleCompareOriginal = { studioViewModel.toggleCompareOriginal() },
                            onSelectPreset = { studioViewModel.selectPreset(it) },
                            onToggleTuneExpanded = { studioViewModel.toggleTuneExpanded() },
                            onBrightnessChange = { studioViewModel.updateBrightness(it) },
                            onContrastChange = { studioViewModel.updateContrast(it) },
                            onSaturationChange = { studioViewModel.updateSaturation(it) },
                            onAddTextLayer = { studioViewModel.addTextLayer() },
                            onSelectTextLayer = { studioViewModel.selectTextLayer(it) },
                            onDoneEditingText = { studioViewModel.doneEditingText() },
                            onTextChange = { id, text -> studioViewModel.updateTextLayerText(id, text) },
                            onMoveTextLayer = { id, dx, dy -> studioViewModel.moveTextLayer(id, dx, dy) },
                            onScaleTextLayer = { id, factor -> studioViewModel.scaleTextLayer(id, factor) },
                            onRotateTextLayer = { id, deg -> studioViewModel.rotateTextLayer(id, deg) },
                            onFontChange = { id, font -> studioViewModel.setTextLayerFont(id, font) },
                            onStyleChange = { id, style -> studioViewModel.setTextLayerStyle(id, style) },
                            onColorChange = { id, hex -> studioViewModel.setTextLayerColorHex(id, hex) },
                            onPillColorChange = { id, hex ->
                                studioViewModel.setTextLayerPillColorHex(id, hex)
                            },
                            onOutlineColorChange = { id, hex ->
                                studioViewModel.setTextLayerOutlineColorHex(id, hex)
                            },
                            onDeleteTextLayer = { studioViewModel.deleteTextLayer(it) },
                            onAddToSlideshow = {
                                val saved = studioViewModel.saveCurrentSlideNow()
                                if (saved != null) {
                                    slideshowViewModel.upsertSlide(saved)
                                    refreshQueueThumbnails(studioState.activeProjectId)
                                    refreshProjectsList()
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Added to slideshow queue.")
                                    }
                                }
                            },
                            onReviewAndUpload = {
                                studioViewModel.saveCurrentSlideNow()
                                BleUploadService.resetState()
                                uploadMode = UploadMode.SINGLE_STUDIO
                            },
                        )
                    } else {
                        SlideshowScreen(
                            uiState = slideshowState,
                            thumbnails = queueThumbnails,
                            onMoveSlide = { from, to ->
                                slideshowViewModel.moveSlide(from, to)
                                refreshProjectsList()
                            },
                            onDeleteSlide = { slideId ->
                                slideshowViewModel.deleteSlide(slideId)
                                queueThumbnails.remove(slideId)
                                refreshProjectsList()
                            },
                            onEditSlide = { slide ->
                                loadSlideIntoStudio(slideshowState.activeProjectId, slide)
                            },
                            onOpenFullscreen = { index -> slideshowViewModel.openFullscreen(index) },
                            onCloseFullscreen = { slideshowViewModel.closeFullscreen() },
                            onSelectPresetInterval = { sec ->
                                slideshowViewModel.setPresetInterval(sec)
                                refreshProjectsList()
                            },
                            onSelectCustomIntervalMode = { slideshowViewModel.selectCustomIntervalMode() },
                            onCustomHmsChange = { h, m, s ->
                                slideshowViewModel.setCustomIntervalHms(h, m, s)
                                refreshProjectsList()
                            },
                            onAddPhotos = {
                                multiPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onStopSlideshow = {
                                displaysState.activeDisplay?.let { clearDisplay(it) }
                            },
                            onReviewAndUpload = {
                                BleUploadService.resetState()
                                uploadMode = UploadMode.SLIDESHOW_QUEUE
                            },
                        )
                    }

                    // Floating 2-tab bottom nav pill (hidden while in Focused Text or Background mode)
                    val isInFocusedMode =
                        selectedTab == TintaTab.STUDIO && studioState.isFocusedMode
                    if (!isInFocusedMode) {
                        TintaBottomNavBar(
                            selectedTab = selectedTab,
                            slideshowCount = slideshowState.totalCount,
                            onSelectTab = { tab ->
                                if (tab == TintaTab.SLIDESHOW) {
                                    slideshowViewModel.refreshFromStorage(studioState.activeProjectId)
                                    refreshQueueThumbnails(studioState.activeProjectId)
                                }
                                selectedTab = tab
                            },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }

            if (showDisplaysSheet) {
                DisplaysBottomSheet(
                    uiState = displaysState,
                    onDismiss = {
                        scanJob?.cancel()
                        displaysController.setScanning(false)
                        showDisplaysSheet = false
                    },
                    onStartScan = { startBleScan() },
                    onSelectSavedDisplay = { displaysController.selectActiveDisplay(it.id) },
                    onConnectNearbyDevice = { device -> connectAndSave(device, null) },
                    onSendColorTestCard = { sendColorTestCard() },
                    onClearDisplay = {
                        displaysState.activeDisplay?.let { clearDisplay(it) }
                    },
                    onRenameDisplay = { displayId, newName ->
                        displaysController.renameDisplay(displayId, newName)
                    },
                    onDeleteDisplay = { displayId ->
                        displaysController.removeDisplay(displayId)
                    },
                )
            }

            if (showProjectsSheet) {
                SavedProjectsSheet(
                    projects = savedProjects,
                    projectThumbStrips = projectThumbStrips,
                    activeProjectId = studioState.activeProjectId,
                    hasUnsavedUnnamedDraft = draftManager.hasUnsavedUnnamedWork(),
                    themeMode = themeMode,
                    onSelectThemeMode = onSelectThemeMode,
                    onDismiss = { showProjectsSheet = false },
                    onCreateNewProject = { name ->
                        guardUnnamedDraft {
                            val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                            val created = projectRepository.createProject(name, spec)
                            persistLastProjectId(created.id)
                            activeProjectName = created.name
                            sourceBitmap = null
                            renderedResult = null
                            queueThumbnails.clear()
                            studioViewModel.setActiveProjectId(created.id)
                            slideshowViewModel.refreshFromStorage(created.id)
                            refreshProjectsList()
                            showProjectsSheet = false
                            selectedTab = TintaTab.STUDIO
                        }
                    },
                    onSaveUnnamedDraft = { name ->
                        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                        val promoted = draftManager.promoteDraftToProject(name, spec)
                        persistLastProjectId(promoted.metadata.id)
                        activeProjectName = promoted.metadata.name
                        studioViewModel.setActiveProjectId(promoted.metadata.id)
                        slideshowViewModel.loadQueue(
                            projectId = promoted.metadata.id,
                            slides = promoted.slides,
                            slideshow = promoted.slideshow,
                            maxActiveSlots = promoted.metadata.targetDevice.maxSlideshowSlots,
                        )
                        refreshQueueThumbnails(promoted.metadata.id)
                        refreshProjectsList()
                        showProjectsSheet = false
                    },
                    onSelectProject = { summary ->
                        if (summary.metadata.id == studioState.activeProjectId) {
                            showProjectsSheet = false
                        } else {
                            guardUnnamedDraft { openProject(summary) }
                        }
                    },
                    onDuplicateProject = { summary, newName ->
                        projectRepository.duplicateProject(summary.metadata.id, newName)
                        refreshProjectsList()
                    },
                    onRenameProject = { summary, newName ->
                        val updated = projectRepository.renameProject(summary.metadata.id, newName)
                        if (updated.id == studioState.activeProjectId) {
                            activeProjectName = updated.name
                        }
                        refreshProjectsList()
                    },
                    onDeleteProject = { summary ->
                        projectRepository.deleteProject(summary.metadata.id)
                        if (summary.metadata.id == studioState.activeProjectId) {
                            resetToEmptyStudio()
                        }
                        refreshProjectsList()
                    },
                )
            }

            uploadMode?.let { mode ->
                val activeSpec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                val summaryLabel =
                    if (mode == UploadMode.SINGLE_STUDIO) {
                        "Current artwork (1 photo)"
                    } else if (slideshowState.totalCount > activeSpec.maxSlideshowSlots) {
                        "First ${activeSpec.maxSlideshowSlots} of ${slideshowState.totalCount} photos"
                    } else if (slideshowState.totalCount == 1) {
                        "1 photo in slideshow"
                    } else {
                        "${slideshowState.totalCount} photos in slideshow"
                    }
                val preview =
                    if (mode == UploadMode.SINGLE_STUDIO) {
                        renderedResult?.previewBitmap
                    } else {
                        slideshowState.slides.firstOrNull()?.let { queueThumbnails[it.id] }
                            ?: renderedResult?.previewBitmap
                    }

                ReviewAndUploadSheet(
                    title = if (mode == UploadMode.SINGLE_STUDIO) "Review & Upload" else "Upload Slideshow",
                    summaryLabel = summaryLabel,
                    previewBitmap = preview,
                    projectSpec = activeSpec,
                    switchIntervalSec =
                        if (mode == UploadMode.SLIDESHOW_QUEUE) slideshowState.switchIntervalSec else null,
                    savedDisplays = displaysState.savedDisplays,
                    uploadState = serviceUploadState,
                    onDismiss = {
                        uploadMode = null
                        BleUploadService.resetState()
                    },
                    onStartUpload = { selected ->
                        startForegroundUpload(mode, selected)
                    },
                    onCancelUpload = { BleUploadService.cancelUpload(context) },
                )
            }

            pendingActionAfterGuard?.let { pendingAction ->
                LeaveUnnamedProjectDialog(
                    onDismiss = {
                        pendingActionAfterGuard = null
                    },
                    onDiscardAndContinue = {
                        draftManager.discardDraft()
                        val action = pendingAction
                        pendingActionAfterGuard = null
                        action()
                    },
                    onNameAndSave = {
                        showNameDraftForGuard = true
                    },
                )
            }

            if (showNameDraftForGuard) {
                ProjectNameDialog(
                    title = "Name & Save Draft",
                    confirmLabel = "Save",
                    initialName = "",
                    onDismiss = { showNameDraftForGuard = false },
                    onConfirm = { name ->
                        showNameDraftForGuard = false
                        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                        draftManager.promoteDraftToProject(name, spec)
                        refreshProjectsList()
                        val action = pendingActionAfterGuard
                        pendingActionAfterGuard = null
                        action?.invoke()
                    },
                )
            }
        }

        SplashOverlay(
            visible = showSplash,
            onDismiss = { showSplash = false },
        )
    }
}
