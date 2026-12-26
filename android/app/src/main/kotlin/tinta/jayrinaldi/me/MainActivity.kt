package tinta.jayrinaldi.me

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
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.ble.InkCardProtocol
import com.tinta.core.ble.service.BleUploadService
import com.tinta.core.ble.transport.AndroidBleTransport
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem
import com.tinta.core.model.SlideshowConfig
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import com.tinta.core.model.activeSlidesForUpload
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.ProjectRepository
import com.tinta.core.storage.ProjectSummary
import com.tinta.feature.displays.DisplayPill
import com.tinta.feature.displays.DisplaysBottomSheet
import com.tinta.feature.displays.FirstRunDisplayScreen
import com.tinta.feature.slideshow.SlideshowScreen
import com.tinta.feature.slideshow.SlideshowViewModel
import com.tinta.feature.studio.EInkPreviewRenderer
import com.tinta.feature.studio.NewCanvasOutcome
import com.tinta.feature.studio.StudioAction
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
import tinta.jayrinaldi.me.coordinators.SlideRenderCoordinator
import tinta.jayrinaldi.me.coordinators.UploadMode
import tinta.jayrinaldi.me.coordinators.UploadOrchestrator
import tinta.jayrinaldi.me.intents.IncomingShareRequest
import tinta.jayrinaldi.me.intents.ShareIntentRouter
import tinta.jayrinaldi.me.permissions.BlePermissionCoordinator
import tinta.jayrinaldi.me.ui.KeepScreenOnEffect
import tinta.jayrinaldi.me.ui.LeaveUnnamedProjectDialog
import tinta.jayrinaldi.me.ui.ProjectNameDialog
import tinta.jayrinaldi.me.ui.ReviewAndUploadSheet
import tinta.jayrinaldi.me.ui.SavedProjectsSheet
import tinta.jayrinaldi.me.ui.SplashOverlay
import tinta.jayrinaldi.me.ui.TintaTab
import tinta.jayrinaldi.me.ui.TintaTopTabBar
import tinta.jayrinaldi.me.ui.theme.ThemeMode
import tinta.jayrinaldi.me.ui.theme.TintaTheme
import java.io.File
import android.graphics.Color as AndroidColor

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
            val useDark = isSystemInDarkTheme()
            DisposableEffect(useDark) {
                val barStyle =
                    if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose {}
            }
            TintaTheme(themeMode = ThemeMode.SYSTEM) {
                val shareRequest by pendingShareRequest.collectAsState()
                TintaAppShell(
                    pendingShare = shareRequest,
                    onShareHandled = { pendingShareRequest.value = null },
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
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val appContainer = remember(context) { (context.applicationContext as TintaApplication).container }
    val projectRepository = appContainer.projectRepository
    val appPrefs = appContainer.appPrefs
    val draftManager = appContainer.draftManager
    val imageCopier = appContainer.imageCopier
    val diagnostics = appContainer.diagnostics
    val scanner = appContainer.scanner
    val displaysController = appContainer.displaysController

    val bitmapVm: TintaBitmapViewModel = viewModel()
    val studioViewModel: StudioViewModel =
        viewModel(
            factory =
                remember(projectRepository, draftManager) {
                    object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            StudioViewModel(
                                projectRepository = projectRepository,
                                draftManager = draftManager,
                                ioDispatcher = Dispatchers.IO,
                                persistDebounceMs = 250L,
                            ) as T
                    }
                },
        )
    val slideshowViewModel: SlideshowViewModel =
        viewModel(
            factory =
                remember(projectRepository, draftManager) {
                    object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            SlideshowViewModel(
                                projectRepository = projectRepository,
                                draftManager = draftManager,
                                ioDispatcher = Dispatchers.IO,
                            ) as T
                    }
                },
        )

    val displaysState by displaysController.uiState.collectAsState()
    val studioState by studioViewModel.uiState.collectAsState()
    val slideshowState by slideshowViewModel.uiState.collectAsState()
    val serviceUploadState by BleUploadService.uploadState.collectAsState()
    val diagEntries by diagnostics.entries.collectAsState()

    var showSplash by rememberSaveable { mutableStateOf(true) }
    var selectedTab by rememberSaveable { mutableStateOf(TintaTab.STUDIO) }
    var showDisplaysSheet by rememberSaveable { mutableStateOf(false) }
    var showProjectsSheet by rememberSaveable { mutableStateOf(false) }
    var uploadMode by rememberSaveable { mutableStateOf<UploadMode?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var hasBlePermission by remember { mutableStateOf(BlePermissionCoordinator.hasBlePermissions(context)) }
    var activeProjectName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingActionAfterGuard by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNameDraftForGuard by remember { mutableStateOf(false) }

    val isServiceBusy =
        serviceUploadState is UploadState.Preparing ||
            serviceUploadState is UploadState.Connecting ||
            serviceUploadState is UploadState.Uploading ||
            serviceUploadState is UploadState.Refreshing
    KeepScreenOnEffect(keepAwake = isServiceBusy)

    fun activeSlidesDir(projectId: String?): File =
        if (projectId != null) projectRepository.slidesDir(projectId) else draftManager.slidesDir()

    fun refreshProjectsList() {
        scope.launch {
            val (list, strips, hasDraft) =
                withContext(Dispatchers.IO) {
                    val projects = projectRepository.listProjects()
                    val thumbStrips =
                        buildMap<String, List<Bitmap>> {
                            projects.forEach { summary ->
                                val loaded = projectRepository.loadProject(summary.metadata.id) ?: return@forEach
                                val bitmaps =
                                    loaded.slides.take(5).mapNotNull { slide ->
                                        val thumb = projectRepository.slideThumbFile(summary.metadata.id, slide)
                                        if (thumb.isFile) BitmapFactory.decodeFile(thumb.absolutePath) else null
                                    }
                                put(summary.metadata.id, bitmaps)
                            }
                        }
                    Triple(projects, thumbStrips, draftManager.hasUnsavedUnnamedWork())
                }
            bitmapVm.savedProjects = list
            bitmapVm.hasUnsavedUnnamedDraft = hasDraft
            bitmapVm.projectThumbStrips.clear()
            bitmapVm.projectThumbStrips.putAll(strips)
        }
    }

    suspend fun renderFullSlidePreview(
        projectId: String?,
        slide: SlideItem,
        fallbackOrientation: ProjectOrientation,
        previewScaleDivisor: Int = 1,
    ): Bitmap? {
        val slideOrientation = slide.effectiveOrientation(fallbackOrientation)
        val currentStudioSlide = studioState.slide
        val currentRendered = bitmapVm.renderedResult
        if (
            previewScaleDivisor == 1 &&
            currentStudioSlide != null &&
            currentStudioSlide == slide &&
            studioState.orientation == slideOrientation &&
            currentRendered != null
        ) {
            return currentRendered.previewBitmap
        }
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        return SlideRenderCoordinator
            .renderSlideFromDisk(
                context = context,
                slidesDir = activeSlidesDir(projectId),
                slide = slide,
                spec = spec,
                orientation = slideOrientation,
                previewScaleDivisor = previewScaleDivisor,
                includeGestureLayers = false,
            )?.previewBitmap
    }

    fun refreshQueueThumbnails(projectId: String?) {
        val slides = slideshowViewModel.uiState.value.slides
        val fallbackOrientation = slideshowViewModel.uiState.value.orientation
        val dir = activeSlidesDir(projectId)
        scope.launch {
            val (loaded, slidesToUpgrade) =
                withContext(Dispatchers.IO) {
                    val map = mutableMapOf<String, Bitmap>()
                    val upgrade = mutableListOf<SlideItem>()
                    slides.forEach { slide ->
                        val thumbFile = File(dir, slide.thumbFile)
                        val bmp =
                            if (thumbFile.isFile) BitmapFactory.decodeFile(thumbFile.absolutePath) else null
                        if (bmp != null) {
                            map[slide.id] = bmp
                            if (minOf(bmp.width, bmp.height) < SlideRenderCoordinator.THUMBNAIL_SHORT_EDGE_PX) {
                                upgrade.add(slide)
                            }
                        } else {
                            upgrade.add(slide)
                        }
                    }
                    map to upgrade
                }
            bitmapVm.queueThumbnails.clear()
            bitmapVm.queueThumbnails.putAll(loaded)

            slidesToUpgrade.forEach { slide ->
                if (slideshowViewModel.uiState.value.activeProjectId != projectId) return@forEach
                val rendered =
                    renderFullSlidePreview(
                        projectId = projectId,
                        slide = slide,
                        fallbackOrientation = fallbackOrientation,
                        previewScaleDivisor = 2,
                    ) ?: return@forEach
                withContext(Dispatchers.IO) {
                    SlideRenderCoordinator.writeThumbnailFile(rendered, File(dir, slide.thumbFile))
                }
                bitmapVm.queueThumbnails[slide.id] = rendered
            }
        }
    }

    fun loadOverlayBitmapsForSlide(
        projectId: String?,
        slide: SlideItem,
    ) {
        if (slide.imageLayers.isEmpty()) return
        val dir = activeSlidesDir(projectId)
        scope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    buildMap<String, Bitmap> {
                        slide.imageLayers.forEach { img ->
                            if (bitmapVm.overlayBitmaps.containsKey(img.assetFileName)) return@forEach
                            val file = File(dir, img.assetFileName)
                            if (file.isFile) {
                                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                                if (bmp != null) put(img.assetFileName, bmp)
                            }
                        }
                    }
                }
            if (loaded.isNotEmpty()) {
                bitmapVm.overlayBitmaps.putAll(loaded)
            }
        }
    }

    fun loadSlideIntoStudio(
        projectId: String?,
        slide: SlideItem,
        orientation: ProjectOrientation = studioState.orientation,
    ) {
        scope.launch {
            val dir = activeSlidesDir(projectId)
            val srcFile = File(dir, slide.sourceFile)
            val decoded =
                withContext(Dispatchers.IO) {
                    if (srcFile.isFile) BitmapFactory.decodeFile(srcFile.absolutePath) else null
                }
            bitmapVm.sourceBitmap = decoded
            studioViewModel.loadSlide(projectId, slide, orientation = orientation)
            loadOverlayBitmapsForSlide(projectId, slide)
            selectedTab = TintaTab.STUDIO
        }
    }

    fun importOverlayUriIntoStudio(uri: Uri) {
        scope.launch {
            val projectId = studioState.activeProjectId
            val layerId = newEntityId()
            val assetFileName = "${ProjectRepository.OVERLAY_PREFIX}$layerId.png"
            val destFile = File(activeSlidesDir(projectId), assetFileName)
            val copied =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val info = imageCopier.copyOverlayPngFromUri(uri, destFile)
                        BitmapFactory.decodeFile(info.file.absolutePath)
                    }.getOrNull()
                }
            if (copied != null) {
                bitmapVm.overlayBitmaps[assetFileName] = copied
                studioViewModel.addImageLayer(assetFileName = assetFileName, layerId = layerId)
                selectedTab = TintaTab.STUDIO
            } else {
                snackbarHostState.showSnackbar("Could not add that overlay image.")
            }
        }
    }

    fun importSingleUriIntoStudio(
        uri: Uri,
        replaceExisting: Boolean = true,
    ) {
        scope.launch {
            val projectId = studioState.activeProjectId
            val existingSlide = if (replaceExisting) studioViewModel.uiState.value.slide else null
            val slideId = existingSlide?.id ?: newEntityId()
            val sourceFileName = existingSlide?.sourceFile?.ifBlank { "$slideId.jpg" } ?: "$slideId.jpg"
            val thumbFileName = existingSlide?.thumbFile?.ifBlank { "$slideId.thumb.png" } ?: "$slideId.thumb.png"
            val dir = activeSlidesDir(projectId)
            val sourceFile = File(dir, sourceFileName)
            val thumbFile = File(dir, thumbFileName)
            val copied =
                withContext(Dispatchers.IO) {
                    val tempFile = if (existingSlide != null) File(dir, "$slideId.tmp.jpg") else sourceFile
                    val resultPair =
                        runCatching {
                            val result = imageCopier.copyFromUri(uri, tempFile)
                            val decoded = BitmapFactory.decodeFile(result.file.absolutePath)
                            if (decoded != null) {
                                if (tempFile != sourceFile) {
                                    if (!tempFile.renameTo(sourceFile)) {
                                        tempFile.copyTo(sourceFile, overwrite = true)
                                        tempFile.delete()
                                    }
                                } else {
                                    SlideRenderCoordinator.writeThumbnailFile(decoded, thumbFile)
                                }
                            } else if (tempFile != sourceFile) {
                                tempFile.delete()
                            }
                            Triple(result, decoded, thumbFile)
                        }.getOrNull()
                    if (resultPair == null && tempFile != sourceFile) {
                        tempFile.delete()
                    }
                    resultPair
                }
            if (copied != null) {
                val (info, decoded, _) = copied
                if (decoded != null) {
                    bitmapVm.sourceBitmap = decoded
                    val slide =
                        if (existingSlide != null) {
                            studioViewModel.replaceBackgroundPhoto(
                                sourceWidth = info.width,
                                sourceHeight = info.height,
                                sourceFile = sourceFileName,
                                thumbFile = thumbFileName,
                            )
                        } else {
                            studioViewModel.startWithNewPhoto(
                                label = "Artwork",
                                sourceWidth = info.width,
                                sourceHeight = info.height,
                                slideId = slideId,
                                sourceFile = sourceFileName,
                                thumbFile = thumbFileName,
                            )
                        }
                    val isAlreadyInSlideshow =
                        slideshowViewModel.uiState.value.slides
                            .any { it.id == slide.id }
                    if (existingSlide == null || isAlreadyInSlideshow) {
                        slideshowViewModel.upsertSlide(slide)
                    }
                    if (existingSlide == null) {
                        refreshQueueThumbnails(projectId)
                    }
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
            val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
            val defaultOrientation = slideshowState.orientation
            val importedSlides =
                withContext(Dispatchers.Default) {
                    uris.mapIndexedNotNull { idx, uri ->
                        runCatching {
                            val slideId = newEntityId()
                            val sourceFile = File(dir, "$slideId.jpg")
                            val thumbFile = File(dir, "$slideId.thumb.png")
                            val info = imageCopier.copyFromUri(uri, sourceFile)
                            val slide =
                                SlideItem(
                                    id = slideId,
                                    label = "Photo ${idx + 1}",
                                    sourceWidth = info.width,
                                    sourceHeight = info.height,
                                )
                            val decoded = BitmapFactory.decodeFile(info.file.absolutePath)
                            if (decoded != null) {
                                val slideOrientation = slide.effectiveOrientation(defaultOrientation)
                                val rendered =
                                    EInkPreviewRenderer.render(
                                        context = context,
                                        source = decoded,
                                        transform = slide.transform,
                                        adjustments = slide.adjustments,
                                        textLayers = slide.textLayers,
                                        background = slide.effectiveBackground,
                                        targetWidth = spec.logicalWidth(slideOrientation),
                                        targetHeight = spec.logicalHeight(slideOrientation),
                                        previewScaleDivisor = 2,
                                        includeGestureLayers = false,
                                    )
                                SlideRenderCoordinator.writeThumbnailFile(rendered.previewBitmap, thumbFile)
                                rendered.recycle()
                                decoded.recycle()
                            }
                            slide
                        }.getOrNull()
                    }
                }
            if (importedSlides.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    importedSlides.forEach { slide ->
                        if (projectId != null) {
                            projectRepository.saveSlide(projectId, slide, addToSlideshowIfMissing = true)
                        } else {
                            draftManager.saveDraftSlide(slide)
                        }
                    }
                }
                importedSlides.forEach { slide -> slideshowViewModel.upsertSlide(slide) }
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
            if (projectId != null) putString("last_project_id", projectId) else remove("last_project_id")
            apply()
        }
    }

    fun openProject(summary: ProjectSummary) {
        scope.launch {
            val loaded =
                withContext(Dispatchers.IO) { projectRepository.loadProject(summary.metadata.id) } ?: return@launch
            persistLastProjectId(loaded.metadata.id)
            activeProjectName = loaded.metadata.name
            bitmapVm.overlayBitmaps.clear()
            val orientation = loaded.metadata.orientation
            slideshowViewModel.loadQueue(
                projectId = loaded.metadata.id,
                slides = loaded.slides,
                slideshow = loaded.slideshow,
                maxActiveSlots = loaded.metadata.targetDevice.maxSlideshowSlots,
                orientation = orientation,
            )
            refreshQueueThumbnails(loaded.metadata.id)
            val firstSlide = loaded.slides.firstOrNull()
            if (firstSlide != null) {
                loadSlideIntoStudio(loaded.metadata.id, firstSlide, orientation = orientation)
            } else {
                bitmapVm.clearCanvasBitmaps()
                studioViewModel.setActiveProjectId(loaded.metadata.id, orientation = orientation)
                selectedTab = TintaTab.STUDIO
            }
            showProjectsSheet = false
        }
    }

    fun resetToEmptyStudio() {
        persistLastProjectId(null)
        activeProjectName = null
        bitmapVm.clearProjectBitmaps()
        studioViewModel.setActiveProjectId(null, orientation = ProjectOrientation.PORTRAIT)
        slideshowViewModel.loadQueue(
            projectId = null,
            slides = emptyList(),
            slideshow = SlideshowConfig(),
            orientation = ProjectOrientation.PORTRAIT,
        )
        selectedTab = TintaTab.STUDIO
    }

    fun guardUnnamedDraft(action: () -> Unit) {
        scope.launch {
            val hasDraft =
                studioState.activeProjectId == null &&
                    withContext(Dispatchers.IO) { draftManager.hasUnsavedUnnamedWork() }
            if (hasDraft) pendingActionAfterGuard = action else action()
        }
    }

    LaunchedEffect(Unit) {
        refreshProjectsList()
        if (studioViewModel.uiState.value.slide != null) {
            // Bitmaps and ViewModels survived configuration change cleanly.
            return@LaunchedEffect
        }
        val hasDraft = withContext(Dispatchers.IO) { draftManager.hasUnsavedUnnamedWork() }
        if (hasDraft) {
            withContext(Dispatchers.IO) { slideshowViewModel.refreshFromStorage(null) }
            refreshQueueThumbnails(null)
        } else {
            val lastId = appPrefs.getString("last_project_id", null)
            val summary =
                if (lastId != null) {
                    withContext(Dispatchers.IO) {
                        projectRepository.listProjects().firstOrNull { it.metadata.id == lastId }
                    }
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

    LaunchedEffect(pendingShare) {
        val req = pendingShare ?: return@LaunchedEffect
        onShareHandled()
        if (req.isSingle) {
            importSingleUriIntoStudio(req.uris.first(), replaceExisting = false)
        } else {
            importMultipleUrisIntoSlideshow(req.uris)
        }
    }

    LaunchedEffect(diagEntries) {
        displaysController.updateDiagnostics(diagEntries)
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasBlePermission = BlePermissionCoordinator.hasBlePermissions(context)
        }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            if (uri != null) importSingleUriIntoStudio(uri)
        }

    val overlayPhotoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            if (uri != null) importOverlayUriIntoStudio(uri)
        }

    val multiPhotoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris: List<Uri> ->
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
                    .catch { err -> displaysController.setError(err.message ?: "Bluetooth scan failed.") }
                    .collect { devices -> displaysController.updateDiscoveredDevices(devices) }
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

    fun openColorTestCardReview() {
        showDisplaysSheet = false
        BleUploadService.resetState()
        uploadMode = UploadMode.COLOR_TEST_CARD
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        scope.launch {
            bitmapVm.utilityPreviewBitmap = UploadOrchestrator.generateTestCardPreview(spec)
        }
    }

    fun openClearDisplayReview() {
        showDisplaysSheet = false
        BleUploadService.resetState()
        uploadMode = UploadMode.CLEAR_DISPLAY
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        bitmapVm.utilityPreviewBitmap = UploadOrchestrator.generateClearDisplayPreview(spec)
    }

    fun startForegroundUpload(
        mode: UploadMode,
        targetDisplay: DisplayProfile,
    ) {
        if (!BlePermissionCoordinator.hasBlePermissions(context)) {
            permissionLauncher.launch(BlePermissionCoordinator.allRequestedPermissions())
            return
        }
        scope.launch {
            val payload =
                UploadOrchestrator.buildPayload(
                    context = context,
                    mode = mode,
                    targetDisplay = targetDisplay,
                    studioSlide = studioState.slide,
                    studioOrientation = studioState.orientation,
                    sourceBitmap = bitmapVm.sourceBitmap,
                    renderedResult = bitmapVm.renderedResult,
                    overlayBitmaps = bitmapVm.overlayBitmaps.toMap(),
                    slideshowSlides = slideshowState.slides,
                    slideshowOrientation = slideshowState.orientation,
                    slideshowIntervalSec = slideshowState.switchIntervalSec,
                    activeSlidesDir = activeSlidesDir(slideshowState.activeProjectId),
                )
            if (payload == null) {
                snackbarHostState.showSnackbar("No image is ready to upload yet.")
                return@launch
            }
            UploadOrchestrator.startForegroundUpload(context, targetDisplay, payload)
        }
    }

    fun handleStudioAction(action: StudioAction) {
        when (action) {
            StudioAction.PickPhoto ->
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            StudioAction.AddImageOverlay ->
                overlayPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            is StudioAction.AddShapeLayer -> studioViewModel.addShapeLayer(action.type)
            StudioAction.StartSolid -> {
                bitmapVm.sourceBitmap = null
                studioViewModel.startWithBackground(CanvasBackground.Solid("#FFFFFF"))
            }
            StudioAction.StartGradient -> {
                bitmapVm.sourceBitmap = null
                studioViewModel.startWithBackground(CanvasBackground.Gradient())
            }
            StudioAction.NewCanvas -> {
                val currentSlideId = studioState.slide?.id
                val isInSlideshow =
                    currentSlideId != null && slideshowState.slides.any { it.id == currentSlideId }
                if (studioViewModel.requestNewCanvas(isInSlideshow) == NewCanvasOutcome.RESET_IMMEDIATELY) {
                    bitmapVm.clearCanvasBitmaps()
                    refreshProjectsList()
                }
            }
            StudioAction.DismissNewCanvasDialog -> studioViewModel.dismissNewCanvasConfirmDialog()
            StudioAction.AddToSlideshowAndNew -> {
                val saved = studioViewModel.confirmAddToSlideshowAndNew()
                if (saved != null) {
                    slideshowViewModel.upsertSlide(saved)
                    refreshQueueThumbnails(studioState.activeProjectId)
                    refreshProjectsList()
                }
                bitmapVm.clearCanvasBitmaps()
            }
            StudioAction.DiscardAndNew -> {
                studioViewModel.confirmDiscardAndNew()
                bitmapVm.clearCanvasBitmaps()
            }
            StudioAction.EnterBackgroundMode -> studioViewModel.enterBackgroundMode()
            StudioAction.ExitBackgroundMode -> studioViewModel.exitBackgroundMode()
            is StudioAction.SelectBackground -> studioViewModel.setBackground(action.background)
            is StudioAction.UpdateSolidColor -> studioViewModel.updateSolidBackgroundColor(action.hex)
            is StudioAction.UpdateGradientStop ->
                studioViewModel.updateGradientStopColor(action.index, action.hex)
            StudioAction.AddGradientStop -> studioViewModel.addGradientStop()
            is StudioAction.RemoveGradientStop -> studioViewModel.removeGradientStop(action.index)
            is StudioAction.SelectGradientDirection -> studioViewModel.setGradientDirection(action.direction)
            is StudioAction.TransformDelta ->
                studioViewModel.applyTransformDelta(action.scaleFactor, action.panDx, action.panDy)
            StudioAction.Rotate90 -> studioViewModel.rotate90()
            StudioAction.ResetTransform -> studioViewModel.resetTransform()
            StudioAction.ToggleCompareOriginal -> studioViewModel.toggleCompareOriginal()
            is StudioAction.SelectPreset -> studioViewModel.selectPreset(action.preset)
            StudioAction.ToggleTuneExpanded -> studioViewModel.toggleTuneExpanded()
            is StudioAction.BrightnessChange -> studioViewModel.updateBrightness(action.value)
            is StudioAction.ContrastChange -> studioViewModel.updateContrast(action.value)
            is StudioAction.SaturationChange -> studioViewModel.updateSaturation(action.value)
            StudioAction.ResetTune -> studioViewModel.resetTune()
            StudioAction.AddTextLayer -> studioViewModel.addTextLayer()
            is StudioAction.SelectTextLayer -> studioViewModel.selectTextLayer(action.id)
            StudioAction.ToggleOrientation -> {
                studioViewModel.toggleOrientation()
                val updatedSlide = studioViewModel.uiState.value.slide
                if (updatedSlide != null && slideshowState.slides.any { it.id == updatedSlide.id }) {
                    slideshowViewModel.upsertSlide(updatedSlide)
                }
            }
            StudioAction.DoneEditingText -> studioViewModel.doneEditingText()
            is StudioAction.TextChange -> studioViewModel.updateTextLayerText(action.id, action.text)
            is StudioAction.MoveTextLayer -> studioViewModel.moveTextLayer(action.id, action.dx, action.dy)
            is StudioAction.ScaleTextLayer -> studioViewModel.scaleTextLayer(action.id, action.factor)
            is StudioAction.RotateTextLayer -> studioViewModel.rotateTextLayer(action.id, action.deltaDeg)
            is StudioAction.FontChange -> studioViewModel.setTextLayerFont(action.id, action.font)
            is StudioAction.StyleChange -> studioViewModel.setTextLayerStyle(action.id, action.style)
            is StudioAction.ColorChange -> studioViewModel.setTextLayerColorHex(action.id, action.hex)
            is StudioAction.PillColorChange -> studioViewModel.setTextLayerPillColorHex(action.id, action.hex)
            is StudioAction.OutlineColorChange ->
                studioViewModel.setTextLayerOutlineColorHex(action.id, action.hex)
            is StudioAction.DeleteTextLayer -> studioViewModel.deleteTextLayer(action.id)
            is StudioAction.SelectImageLayer -> studioViewModel.selectImageLayer(action.id)
            is StudioAction.MoveImageLayer -> studioViewModel.moveImageLayer(action.id, action.dx, action.dy)
            is StudioAction.ScaleImageLayer -> studioViewModel.scaleImageLayer(action.id, action.factor)
            is StudioAction.RotateImageLayer -> studioViewModel.rotateImageLayer(action.id, action.deltaDeg)
            is StudioAction.ResetImageLayer -> studioViewModel.resetImageLayerTransform(action.id)
            is StudioAction.DeleteImageLayer -> {
                val removedAsset = studioViewModel.deleteImageLayer(action.id)
                if (removedAsset != null) {
                    bitmapVm.overlayBitmaps.remove(removedAsset)
                    if (studioState.activeProjectId == null) {
                        scope.launch(Dispatchers.IO) {
                            File(draftManager.slidesDir(), removedAsset).delete()
                        }
                    }
                }
            }
            is StudioAction.SelectShapeLayer -> studioViewModel.selectShapeLayer(action.id)
            is StudioAction.MoveShapeLayer -> studioViewModel.moveShapeLayer(action.id, action.dx, action.dy)
            is StudioAction.ScaleShapeLayer -> studioViewModel.scaleShapeLayer(action.id, action.factor)
            is StudioAction.RotateShapeLayer -> studioViewModel.rotateShapeLayer(action.id, action.deltaDeg)
            is StudioAction.ShapeFillColorChange -> studioViewModel.setShapeFillColorHex(action.id, action.hex)
            is StudioAction.ShapeStrokeColorChange ->
                studioViewModel.setShapeStrokeColorHex(action.id, action.hex)
            is StudioAction.ShapeStrokeWidthChange ->
                studioViewModel.setShapeStrokeWidthDp(action.id, action.widthDp)
            is StudioAction.DeleteShapeLayer -> studioViewModel.deleteShapeLayer(action.id)
            is StudioAction.BringOverlayForward -> studioViewModel.bringOverlayForward(action.id)
            is StudioAction.SendOverlayBackward -> studioViewModel.sendOverlayBackward(action.id)
            StudioAction.AddToSlideshow -> {
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { studioViewModel.saveCurrentSlideNow() }
                    if (saved != null) {
                        slideshowViewModel.upsertSlide(saved)
                        refreshQueueThumbnails(studioState.activeProjectId)
                        refreshProjectsList()
                        snackbarHostState.showSnackbar("Added to slideshow queue.")
                    }
                }
            }
            StudioAction.ReviewAndUpload -> {
                scope.launch {
                    withContext(Dispatchers.IO) { studioViewModel.saveCurrentSlideNow() }
                    BleUploadService.resetState()
                    uploadMode = UploadMode.SINGLE_STUDIO
                }
            }
        }
    }

    // Conflated live preview loop (fast half-res pass while gestures are active)
    LaunchedEffect(Unit) {
        snapshotFlow {
            val bmp = bitmapVm.sourceBitmap
            val slide = studioState.slide
            if (slide != null && (bmp != null || !slide.usesPhotoBackground)) {
                Triple(bmp, slide, studioState.orientation)
            } else {
                null
            }
        }.filterNotNull()
            .conflate()
            .collect { (bmp, slide, orientation) ->
                val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                val snapshotOverlays = bitmapVm.overlayBitmaps.toMap()
                val fastGen = bitmapVm.renderGeneration.incrementAndGet()
                val fastResult =
                    withContext(Dispatchers.Default) {
                        EInkPreviewRenderer.render(
                            context = context,
                            source = bmp,
                            transform = slide.transform,
                            adjustments = slide.adjustments,
                            textLayers = slide.textLayers,
                            background = slide.effectiveBackground,
                            imageLayers = slide.imageLayers,
                            shapeLayers = slide.shapeLayers,
                            overlayBitmaps = snapshotOverlays,
                            targetWidth = spec.logicalWidth(orientation),
                            targetHeight = spec.logicalHeight(orientation),
                            previewScaleDivisor = 2,
                        )
                    }
                if (fastGen > bitmapVm.fullResGeneration.get()) {
                    bitmapVm.renderedResult = fastResult
                } else {
                    fastResult.recycle()
                }
            }
    }

    // Full-res settle pass + JSON/thumbnail save after gestures pause
    LaunchedEffect(
        bitmapVm.sourceBitmap,
        studioState.orientation,
        studioState.slide?.background,
        studioState.slide?.transform,
        studioState.slide?.adjustments,
        studioState.slide?.textLayers,
        studioState.slide?.imageLayers,
        studioState.slide?.shapeLayers,
        bitmapVm.overlayBitmaps.size,
    ) {
        val slide = studioState.slide ?: return@LaunchedEffect
        val bmp = bitmapVm.sourceBitmap
        if (bmp == null && slide.usesPhotoBackground) return@LaunchedEffect
        val orientation = studioState.orientation
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        val snapshotOverlays = bitmapVm.overlayBitmaps.toMap()
        delay(140L)
        val fullGen = bitmapVm.renderGeneration.incrementAndGet()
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
                    imageLayers = slide.imageLayers,
                    shapeLayers = slide.shapeLayers,
                    overlayBitmaps = snapshotOverlays,
                    targetWidth = spec.logicalWidth(orientation),
                    targetHeight = spec.logicalHeight(orientation),
                    previewScaleDivisor = 1,
                )
            }
        bitmapVm.fullResGeneration.set(fullGen)
        bitmapVm.renderedResult = fullResult
        studioViewModel.setRendering(false)

        val dir = activeSlidesDir(studioState.activeProjectId)
        withContext(Dispatchers.IO) {
            studioViewModel.saveCurrentSlideNow()
            SlideRenderCoordinator.writeThumbnailFile(fullResult.previewBitmap, File(dir, slide.thumbFile))
        }
        bitmapVm.queueThumbnails[slide.id] = fullResult.previewBitmap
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
                    val isInFocusedMode = selectedTab == TintaTab.STUDIO && studioState.isFocusedMode
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .statusBarsPadding(),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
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
                        if (!isInFocusedMode) {
                            TintaTopTabBar(
                                selectedTab = selectedTab,
                                slideshowCount = slideshowState.totalCount,
                                onSelectTab = { tab ->
                                    if (tab == TintaTab.SLIDESHOW) {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                slideshowViewModel.refreshFromStorage(studioState.activeProjectId)
                                            }
                                            refreshQueueThumbnails(studioState.activeProjectId)
                                        }
                                    }
                                    selectedTab = tab
                                },
                            )
                        }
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
                                bitmapVm.renderedResult?.originalCroppedBitmap
                            } else {
                                bitmapVm.renderedResult?.previewBitmap
                            }
                        val isCurrentSlideInSlideshow =
                            studioState.slide?.id?.let { slideId ->
                                slideshowState.slides.any { it.id == slideId }
                            } == true
                        StudioScreen(
                            uiState = studioState,
                            previewBitmap = activePreview,
                            onAction = ::handleStudioAction,
                            isInSlideshow = isCurrentSlideInSlideshow,
                            backgroundOnlyBitmap = bitmapVm.renderedResult?.backgroundOnlyBitmap,
                            textOverlayBitmap = bitmapVm.renderedResult?.textOverlayBitmap,
                            overlayBitmaps = bitmapVm.overlayBitmaps,
                        )
                    } else {
                        SlideshowScreen(
                            uiState = slideshowState,
                            thumbnails = bitmapVm.queueThumbnails,
                            onMoveSlide = { from, to ->
                                slideshowViewModel.moveSlide(from, to)
                                refreshProjectsList()
                            },
                            onDeleteSlide = { slideId ->
                                slideshowViewModel.deleteSlide(slideId)
                                bitmapVm.queueThumbnails.remove(slideId)
                                refreshProjectsList()
                            },
                            onDuplicateSlide = { slideId ->
                                scope.launch {
                                    val duplicated = slideshowViewModel.duplicateSlideAsync(slideId)
                                    if (duplicated != null) {
                                        bitmapVm.queueThumbnails[slideId]?.let { bmp ->
                                            bitmapVm.queueThumbnails[duplicated.id] = bmp
                                        }
                                        refreshProjectsList()
                                        snackbarHostState.showSnackbar("Slide duplicated.")
                                    }
                                }
                            },
                            onEditSlide = { slide ->
                                loadSlideIntoStudio(slideshowState.activeProjectId, slide)
                            },
                            onRenderFullscreenSlide = { slide ->
                                renderFullSlidePreview(
                                    projectId = slideshowState.activeProjectId,
                                    slide = slide,
                                    fallbackOrientation = slideshowState.orientation,
                                )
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
                            onNewSlide = {
                                val currentSlideId = studioState.slide?.id
                                val isInSlideshow =
                                    currentSlideId != null &&
                                        slideshowState.slides.any { it.id == currentSlideId }
                                if (studioViewModel.requestNewCanvas(isInSlideshow) ==
                                    NewCanvasOutcome.RESET_IMMEDIATELY
                                ) {
                                    bitmapVm.clearCanvasBitmaps()
                                    refreshProjectsList()
                                }
                                selectedTab = TintaTab.STUDIO
                            },
                            onPlayStoredSlideshow = {
                                BleUploadService.resetState()
                                uploadMode = UploadMode.PLAY_STORED_SLIDESHOW
                            },
                            onStopSlideshow = { openClearDisplayReview() },
                            onReviewAndUpload = {
                                BleUploadService.resetState()
                                uploadMode = UploadMode.SLIDESHOW_QUEUE
                            },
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
                    onSendColorTestCard = { openColorTestCardReview() },
                    onClearDisplay = { openClearDisplayReview() },
                    onRenameDisplay = { displayId, newName ->
                        displaysController.renameDisplay(displayId, newName)
                    },
                    onDeleteDisplay = { displayId -> displaysController.removeDisplay(displayId) },
                )
            }

            if (showProjectsSheet) {
                SavedProjectsSheet(
                    projects = bitmapVm.savedProjects,
                    projectThumbStrips = bitmapVm.projectThumbStrips,
                    activeProjectId = studioState.activeProjectId,
                    hasUnsavedUnnamedDraft = bitmapVm.hasUnsavedUnnamedDraft,
                    onDismiss = { showProjectsSheet = false },
                    onCreateNewProject = { name ->
                        guardUnnamedDraft {
                            scope.launch {
                                val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                                val created =
                                    withContext(Dispatchers.IO) { projectRepository.createProject(name, spec) }
                                persistLastProjectId(created.id)
                                activeProjectName = created.name
                                bitmapVm.clearProjectBitmaps()
                                studioViewModel.setActiveProjectId(created.id, orientation = created.orientation)
                                withContext(Dispatchers.IO) { slideshowViewModel.refreshFromStorage(created.id) }
                                refreshProjectsList()
                                showProjectsSheet = false
                                selectedTab = TintaTab.STUDIO
                            }
                        }
                    },
                    onSaveUnnamedDraft = { name ->
                        scope.launch {
                            val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                            val promoted =
                                withContext(Dispatchers.IO) {
                                    draftManager.promoteDraftToProject(
                                        name = name,
                                        targetDevice = spec,
                                        orientation = studioState.orientation,
                                    )
                                }
                            persistLastProjectId(promoted.metadata.id)
                            activeProjectName = promoted.metadata.name
                            studioViewModel.setActiveProjectId(
                                promoted.metadata.id,
                                orientation = promoted.metadata.orientation,
                            )
                            slideshowViewModel.loadQueue(
                                projectId = promoted.metadata.id,
                                slides = promoted.slides,
                                slideshow = promoted.slideshow,
                                maxActiveSlots = promoted.metadata.targetDevice.maxSlideshowSlots,
                                orientation = promoted.metadata.orientation,
                            )
                            refreshQueueThumbnails(promoted.metadata.id)
                            refreshProjectsList()
                            showProjectsSheet = false
                        }
                    },
                    onSelectProject = { summary ->
                        if (summary.metadata.id == studioState.activeProjectId) {
                            showProjectsSheet = false
                        } else {
                            guardUnnamedDraft { openProject(summary) }
                        }
                    },
                    onDuplicateProject = { summary, newName ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                projectRepository.duplicateProject(summary.metadata.id, newName)
                            }
                            refreshProjectsList()
                        }
                    },
                    onRenameProject = { summary, newName ->
                        scope.launch {
                            val updated =
                                withContext(Dispatchers.IO) {
                                    projectRepository.renameProject(summary.metadata.id, newName)
                                }
                            if (updated.id == studioState.activeProjectId) {
                                activeProjectName = updated.name
                            }
                            refreshProjectsList()
                        }
                    },
                    onDeleteProject = { summary ->
                        scope.launch {
                            withContext(Dispatchers.IO) { projectRepository.deleteProject(summary.metadata.id) }
                            if (summary.metadata.id == studioState.activeProjectId) {
                                resetToEmptyStudio()
                            }
                            refreshProjectsList()
                        }
                    },
                )
            }

            uploadMode?.let { mode ->
                val activeDisplay = displaysState.activeDisplay
                val activeSpec = activeDisplay?.spec ?: TargetDeviceSpec()
                val preferredPortrait =
                    activeDisplay?.preferredUploadOrientation(ProjectOrientation.PORTRAIT)
                        ?: ProjectOrientation.PORTRAIT
                val preferredLandscape =
                    activeDisplay?.preferredUploadOrientation(ProjectOrientation.LANDSCAPE_CW)
                        ?: ProjectOrientation.LANDSCAPE_CW
                val activeSlidesForSheet =
                    slideshowState.slides.activeSlidesForUpload(activeSpec.maxSlideshowSlots)
                val slideshowPortraitCount =
                    activeSlidesForSheet.count { !it.effectiveOrientation(slideshowState.orientation).isLandscape }
                val slideshowLandscapeCount = activeSlidesForSheet.size - slideshowPortraitCount
                val studioSlideOrientation =
                    studioState.slide?.effectiveOrientation(studioState.orientation) ?: studioState.orientation
                val showPortraitPicker =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> studioSlideOrientation.isPortrait
                        UploadMode.SLIDESHOW_QUEUE -> slideshowPortraitCount > 0
                        else -> false
                    }
                val showLandscapePicker =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> studioSlideOrientation.isLandscape
                        UploadMode.SLIDESHOW_QUEUE -> slideshowLandscapeCount > 0
                        else -> false
                    }
                val firstSlideOrientation =
                    activeSlidesForSheet
                        .firstOrNull()
                        ?.effectiveOrientation(slideshowState.orientation)
                        ?: slideshowState.orientation
                val sheetOrientation =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO ->
                            if (studioSlideOrientation.isLandscape) preferredLandscape else preferredPortrait
                        UploadMode.SLIDESHOW_QUEUE ->
                            if (firstSlideOrientation.isLandscape) preferredLandscape else preferredPortrait
                        UploadMode.PLAY_STORED_SLIDESHOW,
                        UploadMode.COLOR_TEST_CARD,
                        UploadMode.CLEAR_DISPLAY,
                        -> ProjectOrientation.PORTRAIT
                    }
                val orientationSummaryOverride =
                    if (mode == UploadMode.SLIDESHOW_QUEUE &&
                        slideshowPortraitCount > 0 &&
                        slideshowLandscapeCount > 0
                    ) {
                        "$slideshowPortraitCount Portrait · $slideshowLandscapeCount Landscape · ${activeSpec.colorCount}-Color"
                    } else {
                        null
                    }
                val sheetTitle =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> "Review & Upload"
                        UploadMode.SLIDESHOW_QUEUE -> "Upload Slideshow"
                        UploadMode.PLAY_STORED_SLIDESHOW -> "Play Stored Slides"
                        UploadMode.COLOR_TEST_CARD -> "Color Test Card"
                        UploadMode.CLEAR_DISPLAY -> "Clear Display"
                    }
                val summaryLabel =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> "Current artwork (1 photo)"
                        UploadMode.SLIDESHOW_QUEUE ->
                            if (slideshowState.totalCount > activeSpec.maxSlideshowSlots) {
                                "First ${activeSpec.maxSlideshowSlots} of ${slideshowState.totalCount} photos"
                            } else if (slideshowState.totalCount == 1) {
                                "1 photo in slideshow"
                            } else {
                                "${slideshowState.totalCount} photos in slideshow"
                            }
                        UploadMode.PLAY_STORED_SLIDESHOW -> "Play slides already stored on display"
                        UploadMode.COLOR_TEST_CARD -> "6-color calibration test card"
                        UploadMode.CLEAR_DISPLAY -> "Blank white frame"
                    }
                val preview =
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> bitmapVm.renderedResult?.previewBitmap
                        UploadMode.SLIDESHOW_QUEUE,
                        UploadMode.PLAY_STORED_SLIDESHOW,
                        ->
                            slideshowState.slides.firstOrNull()?.let { bitmapVm.queueThumbnails[it.id] }
                                ?: bitmapVm.renderedResult?.previewBitmap
                        UploadMode.COLOR_TEST_CARD,
                        UploadMode.CLEAR_DISPLAY,
                        -> bitmapVm.utilityPreviewBitmap
                    }
                val actionLabel =
                    when (mode) {
                        UploadMode.CLEAR_DISPLAY -> "Clear Display"
                        UploadMode.PLAY_STORED_SLIDESHOW -> "Play Now"
                        else -> "Upload"
                    }
                val noteText =
                    when (mode) {
                        UploadMode.CLEAR_DISPLAY ->
                            "All saved slideshow slots on this display will be cleared."
                        UploadMode.PLAY_STORED_SLIDESHOW ->
                            "Starts or updates playback using images already stored on this display—no image upload required."
                        else -> null
                    }

                ReviewAndUploadSheet(
                    title = sheetTitle,
                    summaryLabel = summaryLabel,
                    previewBitmap = preview,
                    projectSpec = activeSpec,
                    orientation = sheetOrientation,
                    showPortraitOrientationPicker = showPortraitPicker,
                    showLandscapeOrientationPicker = showLandscapePicker,
                    portraitOrientation = preferredPortrait,
                    landscapeOrientation = preferredLandscape,
                    orientationSummaryOverride = orientationSummaryOverride,
                    onSelectOrientation =
                        if (showPortraitPicker || showLandscapePicker) {
                            { nextOrientation ->
                                activeDisplay?.let { display ->
                                    displaysController.updateUploadOrientation(display.id, nextOrientation)
                                }
                            }
                        } else {
                            null
                        },
                    switchIntervalSec =
                        if (mode == UploadMode.SLIDESHOW_QUEUE || mode == UploadMode.PLAY_STORED_SLIDESHOW) {
                            slideshowState.switchIntervalSec
                        } else {
                            null
                        },
                    activeDisplay = activeDisplay,
                    uploadState = serviceUploadState,
                    actionButtonLabel = actionLabel,
                    noteText = noteText,
                    onDismiss = {
                        uploadMode = null
                        bitmapVm.utilityPreviewBitmap = null
                        BleUploadService.resetState()
                    },
                    onStartUpload = { target -> startForegroundUpload(mode, target) },
                    onCancelUpload = { BleUploadService.cancelUpload(context) },
                )
            }

            pendingActionAfterGuard?.let { pendingAction ->
                LeaveUnnamedProjectDialog(
                    onDismiss = { pendingActionAfterGuard = null },
                    onDiscardAndContinue = {
                        val action = pendingAction
                        pendingActionAfterGuard = null
                        scope.launch {
                            withContext(Dispatchers.IO) { draftManager.discardDraft() }
                            action()
                        }
                    },
                    onNameAndSave = { showNameDraftForGuard = true },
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
                        val action = pendingActionAfterGuard
                        pendingActionAfterGuard = null
                        scope.launch {
                            val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                            withContext(Dispatchers.IO) {
                                draftManager.promoteDraftToProject(
                                    name = name,
                                    targetDevice = spec,
                                    orientation = studioState.orientation,
                                )
                            }
                            refreshProjectsList()
                            action?.invoke()
                        }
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
