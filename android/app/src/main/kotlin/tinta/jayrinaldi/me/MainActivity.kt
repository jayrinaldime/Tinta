package tinta.jayrinaldi.me

import android.app.PendingIntent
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
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.core.graphics.scale
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.ble.InkCardProtocol
import com.tinta.core.ble.UploadPayload
import com.tinta.core.ble.service.BleUploadRequest
import com.tinta.core.ble.service.BleUploadService
import com.tinta.core.ble.transport.AndroidBleTransport
import com.tinta.core.eink.ColumnMajorPacker
import com.tinta.core.eink.EInkDitherer
import com.tinta.core.eink.EInkPalette
import com.tinta.core.eink.TestCardGenerator
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.DitherAlgorithm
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
import tinta.jayrinaldi.me.ui.TintaTab
import tinta.jayrinaldi.me.ui.TintaTopTabBar
import tinta.jayrinaldi.me.ui.theme.ThemeMode
import tinta.jayrinaldi.me.ui.theme.TintaTheme
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong
import android.graphics.Color as AndroidColor

private enum class UploadMode {
    SINGLE_STUDIO,
    SLIDESHOW_QUEUE,
    PLAY_STORED_SLIDESHOW,
    COLOR_TEST_CARD,
    CLEAR_DISPLAY,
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
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedResult by remember { mutableStateOf<RenderedEInkResult?>(null) }
    var utilityPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val renderGeneration = remember { AtomicLong(0L) }
    val fullResGeneration = remember { AtomicLong(0L) }

    var activeProjectName by rememberSaveable { mutableStateOf<String?>(null) }
    var savedProjects by remember { mutableStateOf<List<ProjectSummary>>(emptyList()) }
    var hasUnsavedUnnamedDraft by remember { mutableStateOf(false) }
    val queueThumbnails = remember { mutableStateMapOf<String, Bitmap>() }
    val overlayBitmaps = remember { mutableStateMapOf<String, Bitmap>() }
    val projectThumbStrips = remember { mutableStateMapOf<String, List<Bitmap>>() }

    // Unnamed-draft guard state
    var pendingActionAfterGuard by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNameDraftForGuard by remember { mutableStateOf(false) }

    val isServiceBusy =
        serviceUploadState is UploadState.Preparing ||
            serviceUploadState is UploadState.Connecting ||
            serviceUploadState is UploadState.Uploading ||
            serviceUploadState is UploadState.Refreshing
    KeepScreenOnEffect(keepAwake = isServiceBusy)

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
            val targetShortEdge = 276
            val shortEdge = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val scaled =
                if (shortEdge <= targetShortEdge) {
                    bitmap
                } else {
                    val scale = targetShortEdge.toFloat() / shortEdge
                    val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                    bitmap.scale(targetW, targetH, filter = false)
                }
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            if (scaled !== bitmap) scaled.recycle()
        }
    }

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
            savedProjects = list
            hasUnsavedUnnamedDraft = hasDraft
            projectThumbStrips.clear()
            projectThumbStrips.putAll(strips)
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
        val currentRendered = renderedResult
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
        val targetWidth = spec.logicalWidth(slideOrientation)
        val targetHeight = spec.logicalHeight(slideOrientation)
        val dir = activeSlidesDir(projectId)
        return withContext(Dispatchers.Default) {
            val source =
                if (slide.usesPhotoBackground) {
                    val srcFile = File(dir, slide.sourceFile)
                    if (!srcFile.isFile) return@withContext null
                    BitmapFactory.decodeFile(srcFile.absolutePath) ?: return@withContext null
                } else {
                    null
                }
            val slideOverlays =
                buildMap<String, Bitmap> {
                    slide.imageLayers.forEach { img ->
                        val file = File(dir, img.assetFileName)
                        if (file.isFile) {
                            val decoded = BitmapFactory.decodeFile(file.absolutePath)
                            if (decoded != null) put(img.assetFileName, decoded)
                        }
                    }
                }
            try {
                EInkPreviewRenderer
                    .render(
                        context = context,
                        source = source,
                        transform = slide.transform,
                        adjustments = slide.adjustments,
                        textLayers = slide.textLayers,
                        background = slide.effectiveBackground,
                        imageLayers = slide.imageLayers,
                        shapeLayers = slide.shapeLayers,
                        overlayBitmaps = slideOverlays,
                        targetWidth = targetWidth,
                        targetHeight = targetHeight,
                        previewScaleDivisor = previewScaleDivisor,
                        includeGestureLayers = false,
                    ).previewBitmap
            } finally {
                slideOverlays.values.forEach { it.recycle() }
                source?.recycle()
            }
        }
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
                            if (thumbFile.isFile) {
                                BitmapFactory.decodeFile(thumbFile.absolutePath)
                            } else {
                                null
                            }
                        if (bmp != null) {
                            map[slide.id] = bmp
                            if (minOf(bmp.width, bmp.height) < 276) {
                                upgrade.add(slide)
                            }
                        } else {
                            upgrade.add(slide)
                        }
                    }
                    map to upgrade
                }
            queueThumbnails.clear()
            queueThumbnails.putAll(loaded)

            // Upgrade missing or legacy 160px thumbnails to crisp E-Ink-rendered grid previews.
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
                    writeThumbnailFile(rendered, File(dir, slide.thumbFile))
                }
                queueThumbnails[slide.id] = rendered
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
                            if (overlayBitmaps.containsKey(img.assetFileName)) return@forEach
                            val file = File(dir, img.assetFileName)
                            if (file.isFile) {
                                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                                if (bmp != null) put(img.assetFileName, bmp)
                            }
                        }
                    }
                }
            if (loaded.isNotEmpty()) {
                overlayBitmaps.putAll(loaded)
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
            sourceBitmap = decoded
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
            val dir = activeSlidesDir(projectId)
            val destFile = File(dir, assetFileName)
            val copied =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val info = imageCopier.copyOverlayPngFromUri(uri, destFile)
                        val decoded = BitmapFactory.decodeFile(info.file.absolutePath)
                        decoded
                    }.getOrNull()
                }
            if (copied != null) {
                overlayBitmaps[assetFileName] = copied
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
                                    writeThumbnailFile(decoded, thumbFile)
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
                    sourceBitmap = decoded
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
                                    )
                                writeThumbnailFile(rendered.previewBitmap, thumbFile)
                                rendered.previewBitmap.recycle()
                                rendered.originalCroppedBitmap.recycle()
                                decoded.recycle()
                            }
                            slide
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
        scope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    projectRepository.loadProject(summary.metadata.id)
                } ?: return@launch
            persistLastProjectId(loaded.metadata.id)
            activeProjectName = loaded.metadata.name
            overlayBitmaps.clear()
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
                sourceBitmap = null
                renderedResult = null
                studioViewModel.setActiveProjectId(loaded.metadata.id, orientation = orientation)
                selectedTab = TintaTab.STUDIO
            }
            showProjectsSheet = false
        }
    }

    fun resetToEmptyStudio() {
        persistLastProjectId(null)
        activeProjectName = null
        sourceBitmap = null
        renderedResult = null
        queueThumbnails.clear()
        overlayBitmaps.clear()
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
            if (hasDraft) {
                pendingActionAfterGuard = action
            } else {
                action()
            }
        }
    }

    // Initial load of projects, existing draft, or last opened project
    LaunchedEffect(Unit) {
        refreshProjectsList()
        val existingSlide = studioViewModel.uiState.value.slide
        if (existingSlide != null && sourceBitmap == null) {
            // Activity recreated after config change while ViewModels survived: reload source/overlay bitmaps.
            val dir = activeSlidesDir(studioViewModel.uiState.value.activeProjectId)
            if (existingSlide.usesPhotoBackground) {
                sourceBitmap =
                    withContext(Dispatchers.IO) {
                        val srcFile = File(dir, existingSlide.sourceFile)
                        if (srcFile.isFile) BitmapFactory.decodeFile(srcFile.absolutePath) else null
                    }
            }
            loadOverlayBitmapsForSlide(studioViewModel.uiState.value.activeProjectId, existingSlide)
            refreshQueueThumbnails(studioViewModel.uiState.value.activeProjectId)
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

    // Route incoming Share / Open-With intents on both cold & warm launches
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

    val overlayPhotoPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri: Uri? ->
            if (uri != null) importOverlayUriIntoStudio(uri)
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

    fun openColorTestCardReview() {
        showDisplaysSheet = false
        BleUploadService.resetState()
        uploadMode = UploadMode.COLOR_TEST_CARD
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        scope.launch {
            utilityPreviewBitmap =
                withContext(Dispatchers.Default) {
                    val argb = TestCardGenerator.generateArgb(spec.width, spec.height, label = "TINTA")
                    Bitmap.createBitmap(argb, spec.width, spec.height, Bitmap.Config.ARGB_8888)
                }
        }
    }

    fun openClearDisplayReview() {
        showDisplaysSheet = false
        BleUploadService.resetState()
        uploadMode = UploadMode.CLEAR_DISPLAY
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        utilityPreviewBitmap =
            Bitmap.createBitmap(
                IntArray(spec.width * spec.height) { AndroidColor.WHITE },
                spec.width,
                spec.height,
                Bitmap.Config.ARGB_8888,
            )
    }

    fun startForegroundUpload(
        mode: UploadMode,
        targetDisplay: DisplayProfile,
    ) {
        if (!BlePermissionCoordinator.hasBlePermissions(context)) {
            permissionLauncher.launch(BlePermissionCoordinator.allRequestedPermissions())
            return
        }
        val spec = targetDisplay.spec
        val studioBaseOrientation =
            studioState.slide?.effectiveOrientation(studioState.orientation) ?: studioState.orientation
        val studioUploadOrientation = targetDisplay.preferredUploadOrientation(studioBaseOrientation)
        scope.launch {
            val payload =
                withContext(Dispatchers.Default) {
                    when (mode) {
                        UploadMode.SINGLE_STUDIO -> {
                            val expectedPixels = spec.width * spec.height
                            val currentRendered = renderedResult
                            if (currentRendered != null && currentRendered.indices.size == expectedPixels) {
                                UploadPayload.SingleImage(
                                    currentRendered.packForHardware(spec.width, spec.height, studioUploadOrientation),
                                )
                            } else {
                                val slide = studioState.slide ?: return@withContext null
                                val bmp = sourceBitmap
                                if (bmp == null && slide.usesPhotoBackground) return@withContext null
                                val full =
                                    EInkPreviewRenderer.render(
                                        context = context,
                                        source = bmp,
                                        transform = slide.transform,
                                        adjustments = slide.adjustments,
                                        textLayers = slide.textLayers,
                                        background = slide.effectiveBackground,
                                        imageLayers = slide.imageLayers,
                                        shapeLayers = slide.shapeLayers,
                                        overlayBitmaps = overlayBitmaps.toMap(),
                                        targetWidth = spec.logicalWidth(studioUploadOrientation),
                                        targetHeight = spec.logicalHeight(studioUploadOrientation),
                                        previewScaleDivisor = 1,
                                        includeGestureLayers = false,
                                    )
                                val packed =
                                    try {
                                        full.packForHardware(spec.width, spec.height, studioUploadOrientation)
                                    } finally {
                                        full.recycle()
                                    }
                                UploadPayload.SingleImage(packed)
                            }
                        }

                        UploadMode.SLIDESHOW_QUEUE -> {
                            val dir = activeSlidesDir(slideshowState.activeProjectId)
                            val activeSlides = slideshowState.slides.activeSlidesForUpload(spec.maxSlideshowSlots)
                            val packedList =
                                activeSlides.mapNotNull { slide ->
                                    val slideBaseOrientation = slide.effectiveOrientation(slideshowState.orientation)
                                    val slideUploadOrientation =
                                        targetDisplay.preferredUploadOrientation(slideBaseOrientation)
                                    val slideLogicalW = spec.logicalWidth(slideUploadOrientation)
                                    val slideLogicalH = spec.logicalHeight(slideUploadOrientation)
                                    val bmp =
                                        if (slide.usesPhotoBackground) {
                                            val srcFile = File(dir, slide.sourceFile)
                                            if (!srcFile.isFile) return@mapNotNull null
                                            BitmapFactory.decodeFile(srcFile.absolutePath) ?: return@mapNotNull null
                                        } else {
                                            null
                                        }
                                    val slideOverlayBitmaps =
                                        buildMap<String, Bitmap> {
                                            slide.imageLayers.forEach { img ->
                                                val file = File(dir, img.assetFileName)
                                                if (file.isFile) {
                                                    val decoded = BitmapFactory.decodeFile(file.absolutePath)
                                                    if (decoded != null) put(img.assetFileName, decoded)
                                                }
                                            }
                                        }
                                    val rendered =
                                        EInkPreviewRenderer.render(
                                            context = context,
                                            source = bmp,
                                            transform = slide.transform,
                                            adjustments = slide.adjustments,
                                            textLayers = slide.textLayers,
                                            background = slide.effectiveBackground,
                                            imageLayers = slide.imageLayers,
                                            shapeLayers = slide.shapeLayers,
                                            overlayBitmaps = slideOverlayBitmaps,
                                            targetWidth = slideLogicalW,
                                            targetHeight = slideLogicalH,
                                            includeGestureLayers = false,
                                        )
                                    slideOverlayBitmaps.values.forEach { it.recycle() }
                                    bmp?.recycle()
                                    try {
                                        rendered.packForHardware(spec.width, spec.height, slideUploadOrientation)
                                    } finally {
                                        rendered.recycle()
                                    }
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

                        UploadMode.PLAY_STORED_SLIDESHOW -> {
                            UploadPayload.PlayStoredSlideshow(
                                intervalSec = slideshowState.switchIntervalSec,
                            )
                        }

                        UploadMode.COLOR_TEST_CARD -> {
                            val argb = TestCardGenerator.generateArgb(spec.width, spec.height, label = "TINTA")
                            val indices =
                                EInkDitherer.quantize(
                                    argb = argb,
                                    width = spec.width,
                                    height = spec.height,
                                    palette = EInkPalette.SRGB_RGB,
                                    algorithm = DitherAlgorithm.NONE,
                                )
                            UploadPayload.SingleImage(
                                ColumnMajorPacker.pack4bpp(indices, spec.width, spec.height),
                            )
                        }

                        UploadMode.CLEAR_DISPLAY -> {
                            val indices = IntArray(spec.width * spec.height) { 1 }
                            UploadPayload.ClearDisplay(
                                ColumnMajorPacker.pack4bpp(indices, spec.width, spec.height),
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
                        displays = listOf(targetDisplay),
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
            if (slide != null && (bmp != null || !slide.usesPhotoBackground)) {
                Triple(bmp, slide, studioState.orientation)
            } else {
                null
            }
        }.filterNotNull()
            .conflate()
            .collect { (bmp, slide, orientation) ->
                val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                val snapshotOverlays = overlayBitmaps.toMap()
                val fastGen = renderGeneration.incrementAndGet()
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
                // Never overwrite a newer full-res render with a slower-finishing half-res preview.
                if (fastGen > fullResGeneration.get()) {
                    renderedResult = fastResult
                } else {
                    fastResult.recycle()
                }
            }
    }

    // Full-res settle pass + JSON/thumbnail save after gestures pause.
    LaunchedEffect(
        sourceBitmap,
        studioState.orientation,
        studioState.slide?.background,
        studioState.slide?.transform,
        studioState.slide?.adjustments,
        studioState.slide?.textLayers,
        studioState.slide?.imageLayers,
        studioState.slide?.shapeLayers,
        overlayBitmaps.size,
    ) {
        val slide = studioState.slide ?: return@LaunchedEffect
        val bmp = sourceBitmap
        if (bmp == null && slide.usesPhotoBackground) return@LaunchedEffect
        val orientation = studioState.orientation
        val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
        val snapshotOverlays = overlayBitmaps.toMap()
        delay(140L)
        val fullGen = renderGeneration.incrementAndGet()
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
        fullResGeneration.set(fullGen)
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
                    val isInFocusedMode =
                        selectedTab == TintaTab.STUDIO && studioState.isFocusedMode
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
                                        slideshowViewModel.refreshFromStorage(studioState.activeProjectId)
                                        refreshQueueThumbnails(studioState.activeProjectId)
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
                                renderedResult?.originalCroppedBitmap
                            } else {
                                renderedResult?.previewBitmap
                            }
                        val isCurrentSlideInSlideshow =
                            studioState.slide?.id?.let { slideId ->
                                slideshowState.slides.any { it.id == slideId }
                            } == true
                        StudioScreen(
                            uiState = studioState,
                            previewBitmap = activePreview,
                            isInSlideshow = isCurrentSlideInSlideshow,
                            backgroundOnlyBitmap = renderedResult?.backgroundOnlyBitmap,
                            textOverlayBitmap = renderedResult?.textOverlayBitmap,
                            overlayBitmaps = overlayBitmaps,
                            onPickPhoto = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onAddImageOverlay = {
                                overlayPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onAddShapeLayer = { shapeType ->
                                studioViewModel.addShapeLayer(shapeType)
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
                            onResetTune = { studioViewModel.resetTune() },
                            onAddTextLayer = { studioViewModel.addTextLayer() },
                            onSelectTextLayer = { studioViewModel.selectTextLayer(it) },
                            onToggleOrientation = {
                                studioViewModel.toggleOrientation()
                                val updatedSlide = studioViewModel.uiState.value.slide
                                if (updatedSlide != null && slideshowState.slides.any { it.id == updatedSlide.id }) {
                                    slideshowViewModel.upsertSlide(updatedSlide)
                                }
                            },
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
                            onSelectImageLayer = { studioViewModel.selectImageLayer(it) },
                            onMoveImageLayer = { id, dx, dy -> studioViewModel.moveImageLayer(id, dx, dy) },
                            onScaleImageLayer = { id, factor -> studioViewModel.scaleImageLayer(id, factor) },
                            onRotateImageLayer = { id, deg -> studioViewModel.rotateImageLayer(id, deg) },
                            onResetImageLayer = { id -> studioViewModel.resetImageLayerTransform(id) },
                            onDeleteImageLayer = { id ->
                                val removedAsset = studioViewModel.deleteImageLayer(id)
                                if (removedAsset != null) {
                                    overlayBitmaps.remove(removedAsset)
                                    if (studioState.activeProjectId == null) {
                                        File(draftManager.slidesDir(), removedAsset).delete()
                                    }
                                }
                            },
                            onSelectShapeLayer = { studioViewModel.selectShapeLayer(it) },
                            onMoveShapeLayer = { id, dx, dy -> studioViewModel.moveShapeLayer(id, dx, dy) },
                            onScaleShapeLayer = { id, factor -> studioViewModel.scaleShapeLayer(id, factor) },
                            onRotateShapeLayer = { id, deg -> studioViewModel.rotateShapeLayer(id, deg) },
                            onShapeFillColorChange = { id, hex -> studioViewModel.setShapeFillColorHex(id, hex) },
                            onShapeStrokeColorChange = { id, hex ->
                                studioViewModel.setShapeStrokeColorHex(id, hex)
                            },
                            onShapeStrokeWidthChange = { id, widthDp ->
                                studioViewModel.setShapeStrokeWidthDp(id, widthDp)
                            },
                            onDeleteShapeLayer = { studioViewModel.deleteShapeLayer(it) },
                            onBringOverlayForward = { studioViewModel.bringOverlayForward(it) },
                            onSendOverlayBackward = { studioViewModel.sendOverlayBackward(it) },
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
                            onDuplicateSlide = { slideId ->
                                val duplicated = slideshowViewModel.duplicateSlide(slideId)
                                if (duplicated != null) {
                                    queueThumbnails[slideId]?.let { bmp ->
                                        queueThumbnails[duplicated.id] = bmp
                                    }
                                    refreshProjectsList()
                                    scope.launch {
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
                                val outcome = studioViewModel.requestNewCanvas(isInSlideshow)
                                if (outcome == NewCanvasOutcome.RESET_IMMEDIATELY) {
                                    sourceBitmap = null
                                    renderedResult = null
                                    refreshProjectsList()
                                }
                                selectedTab = TintaTab.STUDIO
                            },
                            onPlayStoredSlideshow = {
                                BleUploadService.resetState()
                                uploadMode = UploadMode.PLAY_STORED_SLIDESHOW
                            },
                            onStopSlideshow = {
                                openClearDisplayReview()
                            },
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
                    hasUnsavedUnnamedDraft = hasUnsavedUnnamedDraft,
                    onDismiss = { showProjectsSheet = false },
                    onCreateNewProject = { name ->
                        guardUnnamedDraft {
                            scope.launch {
                                val spec = displaysState.activeDisplay?.spec ?: TargetDeviceSpec()
                                val created =
                                    withContext(Dispatchers.IO) {
                                        projectRepository.createProject(name, spec)
                                    }
                                persistLastProjectId(created.id)
                                activeProjectName = created.name
                                sourceBitmap = null
                                renderedResult = null
                                queueThumbnails.clear()
                                overlayBitmaps.clear()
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
                            withContext(Dispatchers.IO) {
                                projectRepository.deleteProject(summary.metadata.id)
                            }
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
                        UploadMode.SINGLE_STUDIO -> renderedResult?.previewBitmap
                        UploadMode.SLIDESHOW_QUEUE,
                        UploadMode.PLAY_STORED_SLIDESHOW,
                        ->
                            slideshowState.slides.firstOrNull()?.let { queueThumbnails[it.id] }
                                ?: renderedResult?.previewBitmap
                        UploadMode.COLOR_TEST_CARD,
                        UploadMode.CLEAR_DISPLAY,
                        -> utilityPreviewBitmap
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
                        utilityPreviewBitmap = null
                        BleUploadService.resetState()
                    },
                    onStartUpload = { target ->
                        startForegroundUpload(mode, target)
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
                        val action = pendingAction
                        pendingActionAfterGuard = null
                        scope.launch {
                            withContext(Dispatchers.IO) { draftManager.discardDraft() }
                            action()
                        }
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
