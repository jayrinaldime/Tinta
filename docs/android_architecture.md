# Architectural Design: Tinta (Android)

**App Name:** Tinta (`tinta.jayrinaldi.me`)  
**Stack:** Kotlin 2.1, Jetpack Compose (Material 3), Coroutines & Flow, Gradle Multi-Module, Min SDK 37 / Target SDK 37  
**Companion Spec:** [android_app_prd.md](android_app_prd.md)

---

## 1. High-Level Architecture & Module Graph

Tinta uses a **clean, modular architecture** with unidirectional data flow (UDF / MVVM) and strict module boundaries. Core domain models, E-Ink dithering/encoding, and the BLE protocol state machine are isolated from Android framework APIs so they can be **unit-tested rapidly on the JVM** without an emulator or physical hardware.

```mermaid
flowchart TD
    app["app (Shell, Splash, Intent Router, Nav, DI)"]
    studio["feature-studio (Photo Framing, Text/Memes, Dither Preview)"]
    slideshow["feature-slideshow (Unlimited Queue, Interval, Full-Screen)"]
    displays["feature-displays (First-Run Setup, Displays Sheet, Upload Sheet)"]
    ble["core-ble (BLE Scanner, GATT Transport, Protocol Engine)"]
    storage["core-storage (ProjectRepository, DisplayProfileStore)"]
    eink["core-eink (Palettes, cC Optimizer, Dithering, 4bpp Packer)"]
    model["core-model (Pure Kotlin Domain Models)"]

    app --> studio
    app --> slideshow
    app --> displays
    app --> ble
    app --> storage

    studio --> model
    studio --> eink
    slideshow --> model
    displays --> model
    displays --> ble

    ble --> model
    ble --> eink
    storage --> model
    eink --> model
```

### Module Breakdown

| Module | Type | Responsibility | Android Dependency? |
| --- | --- | --- | --- |
| `:core-model` | Kotlin JVM | Immutable data models (`DisplayProfile`, `Project`, `SlideItem`, `CropTransform`, `TextLayer`, `ImageAdjustments`, `UploadProgress`). | None |
| `:core-eink` | Kotlin JVM | 6-color palettes (`CALIBRATED`, `SRGB`), basic adjustments, `cC()` adaptive optimizer, Floyd-Steinberg & Atkinson dithering, column-major 4 bpp packer, `AC 02` packet framing. | None |
| `:core-ble` | Android Library | Split into (1) pure-Kotlin `InkCardProtocol` state machine (`AC 20/2F/21/22 CA`, `AC 02`, `91 02`) + multi-display `UploadCoordinator`, and (2) thin `AndroidBleTransport` wrapping `BluetoothLeScanner` & `BluetoothGatt`. | Only in `transport/` |
| `:core-storage` | Android Library | File + JSON persistence for named Projects (`filesDir/projects/<uuid>/`) with atomic auto-save, rename, duplicate, delete, plus `DisplayProfileStore` (JSON). | Minimal (`Context.filesDir`) |
| `:feature-studio` | Android Library | Empty Studio, pinch-to-zoom & pan canvas, `Aa` movable/pinch-scalable/top-corner-rotatable text overlays, Color Picker, presets & sliders, live E-Ink preview, and non-destructive slide re-editing. | Compose UI |
| `:feature-slideshow` | Android Library | Unlimited Queue grid (`01`–`06` Active + `07+` Standby) with per-slide orientation framing, reorder/duplicate/edit/delete, docked bottom bar (`Switch Every` sheet `30s`..`18h 12m 15s`, New Slide in Studio, Full-Screen, Play Stored Slides, Stop, Upload), Full-Screen viewer with Auto-Play. | Compose UI |
| `:feature-displays` | Android Library | First-Run **Find Your Display** screen, Top-Right **Displays** bottom sheet (unified expandable saved-display cards with inline `552 × 768 · 6-Color · <battery>%` spec line, tap-to-rename local nickname, swipe-left delete with active-display guard, **Color Test** & **Clear** actions, filtered Nearby displays). | Compose UI |
| `:app` | Android App | `MainActivity`, Tinta launch splash, `ACTION_SEND` / `ACTION_SEND_MULTIPLE` / `ACTION_VIEW` intent router, runtime BLE permission coordinator, system-following theme (`ThemeMode.SYSTEM`), top segmented 2-tab switcher (`TintaTopTabBar`) + top-left Saved Projects drawer (`Untitled` instant new projects, `last_project_id` relaunch restore), unified active-target **Review & Upload** sheet (per-display 4-way mounting picker, mixed-orientation support, 5s auto-close on completion, locked while active, two-line progress card, `~22s` refreshing countdown). | Android App |

---

## 2. Core Data Models (`:core-model`)

Keeping all state as clean, serializable Kotlin data classes makes auto-save, non-destructive text editing, and unit testing effortless.

```kotlin
data class TargetDeviceSpec(
    val model: String = "inkcard-A0-6",
    val width: Int = 552,
    val height: Int = 768,
    val colorCount: Int = 6,
    val maxSlideshowSlots: Int = 6,
)

data class DisplayIdentity(
    val primaryTitle: String,       // Custom label if set; else full uppercase MAC address
    val secondarySubtitle: String,  // MAC address when custom label is set; "" when unnamed
    val pillTitle: String,          // Custom label if set; else last 3 MAC octets (e.g., "DD:45:28")
    val hasCustomLabel: Boolean,
)

data class DisplayProfile(
    val id: String,                 // UUID (or legacy BLE MAC / offline ID)
    val bleAddress: String?,        // null for offline manual profile
    val nickname: String,           // Custom local label; "" = unnamed (MAC-first display)
    val spec: TargetDeviceSpec = TargetDeviceSpec(),
    val lastBatteryPercent: Int? = null,
    val lastStoredCount: Int? = null,
    val portraitUploadOrientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val landscapeUploadOrientation: ProjectOrientation = ProjectOrientation.LANDSCAPE_CW,
)

enum class ProjectOrientation { PORTRAIT, PORTRAIT_UPSIDE_DOWN, LANDSCAPE_CW, LANDSCAPE_CCW }
enum class GradientDirection { VERTICAL, HORIZONTAL, DIAGONAL_TL_BR, DIAGONAL_TR_BL }

sealed interface CanvasBackground {
    data object Photo : CanvasBackground
    data class Solid(val colorHex: String = "#FFFFFF") : CanvasBackground
    data class Gradient(
        val colorsHex: List<String>, // 2 to 4 stops
        val direction: GradientDirection = GradientDirection.VERTICAL,
    ) : CanvasBackground
}

data class ProjectMetadata(         // Stored in project.json
    val schemaVersion: Int = 1,
    val id: String,                 // UUID
    val name: String,               // Non-empty for saved projects
    val targetDevice: TargetDeviceSpec = TargetDeviceSpec(),
    val orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class SlideshowConfig(         // Stored in slideshow.json
    val schemaVersion: Int = 1,
    val switchIntervalSec: Int = 1800, // Clamped 30..65535
    val slideOrder: List<String> = emptyList(), // Ordered slide UUIDs
)

data class SlideItem(               // Stored in slides/<slide-uuid>.json
    val schemaVersion: Int = 1,
    val id: String,                 // UUID (never an index)
    val label: String,
    val sourceFile: String? = null, // "<slide-uuid>.jpg" (null for solid/gradient signboards)
    val thumbFile: String,          // "<slide-uuid>.thumb.png"
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val background: CanvasBackground? = null, // null defaults to Photo for v1.0 compatibility
    val orientation: ProjectOrientation? = null, // Per-slide orientation; null falls back to ProjectMetadata.orientation
    val transform: CropTransform = CropTransform(),
    val adjustments: ImageAdjustments = ImageAdjustments(),
    val textLayers: List<TextLayer> = emptyList(),
    val imageLayers: List<ImageLayer> = emptyList(), // Epic 10 foreground image overlays
    val shapeLayers: List<ShapeLayer> = emptyList(), // Epic 10 basic vector shapes
)

data class CropTransform(
    val scale: Float = 1f,          // Relative to cover-fit (0.5f..6f)
    val offsetX: Float = 0f,        // Normalized (-1f..1f)
    val offsetY: Float = 0f,
    val rotationDegrees: Int = 0,   // 0, 90, 180, 270
)

data class TextLayer(
    val id: String,                 // UUID
    val text: String,               // Supports English, Japanese, any Unicode
    val x: Float = 0.5f,            // Normalized 0..1 on canvas
    val y: Float = 0.2f,
    val sizeSp: Float = 36f,        // Scaled by pinch gesture
    val rotationDeg: Float = 0f,    // Free angle via top-right corner handle
    val font: TextFont = TextFont.MEME,
    val colorHex: String = "#FFFFFF",
    val style: TextBoxStyle = TextBoxStyle.OUTLINE,
    val pillColorHex: String? = null,    // Custom Pill fill color (null = auto contrast)
    val outlineColorHex: String? = null, // Custom Outline stroke color (null = auto contrast)
)

data class ImageLayer(              // Epic 10 foreground design overlay (logo, sticker, QR)
    val id: String,                 // UUID
    val assetFileName: String,      // Scoped local file inside project folder
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.4f,
    val rotationDeg: Float = 0f,
    val zIndex: Int = 0,
)

enum class ShapeType { RECTANGLE, ROUNDED_RECT, CIRCLE, TRIANGLE, LINE, ARROW }

data class ShapeLayer(              // Epic 10 basic geometric shapes for signboards & graphic art
    val id: String,                 // UUID
    val type: ShapeType = ShapeType.ROUNDED_RECT,
    val x: Float = 0.5f,            // Normalized 0..1 center
    val y: Float = 0.5f,
    val widthNorm: Float = 0.4f,    // Normalized width/height on canvas
    val heightNorm: Float = 0.25f,
    val rotationDeg: Float = 0f,
    val fillColorHex: String? = "#DFB456",   // null = unfilled / transparent interior
    val strokeColorHex: String? = "#1C2327", // null = borderless
    val strokeWidthDp: Float = 3f,           // Line / border thickness
    val zIndex: Int = 0,
)

enum class TextFont { MEME, CLEAN, SERIF, CUTE, MONO }
enum class TextBoxStyle { OUTLINE, PILL, PLAIN }
```

### Non-Destructive Project Storage & `.tinta` File Format (`:core-storage`)

**Where projects are stored:**
- **Active local library:** App-private internal storage (`/data/data/tinta.jayrinaldi.me/files/projects/<project-uuid>/`). This requires **zero storage permissions**, supports instant atomic auto-save, and prevents gallery cleaners or other apps from breaking saved projects.
- **No raw filesystem browsing needed for normal use:** Users browse, rename, and swipe-delete projects inside Tinta's top-left **Saved Projects** drawer.
- **Optional Backup / Transfer (`.tinta` bundle):** For users who want to back up or share a project via Files / Drive / another phone, Tinta can export/import a single **`.tinta`** file (a standard ZIP archive of the project folder) using Android's Storage Access Framework (`CreateDocument` / `OpenDocument` — still zero storage permissions).

```text
<app filesDir>/
├── displays.json                        # Saved DisplayProfile list + active display ID
└── projects/
    └── <project-uuid>/
        ├── project.json                 # ProjectMetadata (id, name, targetDevice, timestamps)
        ├── slideshow.json               # SlideshowConfig (switchIntervalSec, slideOrder[])
        └── slides/
            ├── <slide-uuid>.json        # SlideItem (transform, adjustments, textLayers[])
            ├── <slide-uuid>.jpg         # Copied original image (max 2048px long edge)
            └── <slide-uuid>.thumb.png   # Cached 276px-short-edge (276×384 / 384×276) nearest-neighbor E-Ink preview thumbnail
```

**1. `project.json` (Project Metadata & Target Device Spec — `schemaVersion: 1`):**
```json
{
  "schemaVersion": 1,
  "id": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "name": "Japan Trip",
  "targetDevice": {
    "model": "inkcard-A0-6",
    "width": 552,
    "height": 768,
    "colorCount": 6,
    "maxSlideshowSlots": 6
  },
  "orientation": "PORTRAIT",
  "createdAtEpochMs": 1797944700000,
  "updatedAtEpochMs": 1797945120000
}
```
- **Device-Model Compatibility:** Every project locks to the `targetDevice` dimensions and color count (`width`, `height`, `colorCount`) of the E-Ink model it was created for. It can be uploaded to **any number of displays matching that spec** (e.g., multiple `552 × 768 · 6-Color` displays), while **Review & Upload** automatically prevents uploading to incompatible display models/dimensions.

**2. `slideshow.json` (Slideshow Order & Interval — `schemaVersion: 1`):**
```json
{
  "schemaVersion": 1,
  "switchIntervalSec": 1800,
  "slideOrder": [
    "550e8400-e29b-41d4-a716-446655440000",
    "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    "1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed"
  ]
}
```

**3. `slides/<slide-uuid>.json` (Per-Slide Non-Destructive File — `schemaVersion: 1`):**
```json
{
  "schemaVersion": 1,
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "label": "Kyoto Sunset",
  "sourceFile": "550e8400-e29b-41d4-a716-446655440000.jpg",
  "thumbFile": "550e8400-e29b-41d4-a716-446655440000.thumb.png",
  "sourceWidth": 1536,
  "sourceHeight": 2048,
  "transform": {
    "scale": 1.35,
    "offsetX": -0.04,
    "offsetY": 0.08,
    "rotationDegrees": 0
  },
  "adjustments": {
    "preset": "PHOTO_CALIBRATED",
    "palette": "CALIBRATED",
    "dither": "FLOYD_STEINBERG",
    "useAppOptimizer": false,
    "brightness": 1.20,
    "contrast": 1.08,
    "saturation": 1.18,
    "simulatePhysicalEInk": true
  },
  "textLayers": [
    {
      "id": "6ba7b810-9dad-11d1-80b4-00c04fd430c8",
      "text": "京都の夕日",
      "x": 0.5,
      "y": 0.18,
      "sizeSp": 36.0,
      "rotationDeg": -6.5,
      "font": "MEME",
      "colorHex": "#FFFFFF",
      "style": "OUTLINE"
    }
  ]
}
```
- **UUIDs everywhere (never positional indices):** Every project, slide, and text layer uses a generated UUID (`UUID.randomUUID().toString()`). Slide playback order is defined exclusively by `slideOrder[]` in `slideshow.json`, so reordering or deleting slides never requires renaming files or re-indexing IDs.
- **Why 3 focused files (`project.json`, `slideshow.json`, `slides/<id>.json`)?** Each file owns one concern: renaming only touches `project.json`, reordering or changing the interval only touches `slideshow.json`, editing a photo/text only rewrites its own `slides/<id>.json`, and deleting a slide cleanly removes its 3 `<id>.*` files and updates `slideshow.json`.
- **Why no binary `.bin` cache on disk?** Re-encoding a `552 × 768` frame into `211,968` bytes takes `< 150 ms` on-device right before upload, so keeping only JSON + capped `2048 px` originals + thumbnails keeps projects small and always 100% non-destructive.
- **Unnamed Drafts & Relaunch Restore:** Held in `cacheDir/draft/` until named. Switching projects or tapping **New** (which instantly creates a named **`Untitled`** project) while an unnamed draft has content triggers the *"Leave unnamed project?"* guard (*Name & Save First* / *Discard & Leave* / *Cancel*). Once named, it moves atomically into `filesDir/projects/<uuid>/` and auto-saves on every change. The active project ID is also persisted in `SharedPreferences` (`tinta_prefs` → `last_project_id`) so relaunching **Tinta** automatically reopens the last selected project.

---

## 3. Image & Text Rendering Pipeline (`:core-eink` + `:feature-studio`)

```mermaid
flowchart LR
    bg["Background (Photo + CropTransform, Solid, or 2-4 Stop Gradient)"] --> canvas["Render Logical Canvas (552×768 or 768×552)"]
    canvas --> opt["Adjustments / cC() Optimizer"]
    overlays["TextLayers + Emojis + ImageLayers"] --> comp["Composite Full-Color Layers"]
    opt --> comp
    comp --> dither["Single 6-Color Quantize & Dither (FS / Atkinson / None)"]
    dither --> prev["Physical Pigment Preview Bitmap"]
    dither --> rot["Auto-Rotate 90° CW/CCW if Landscape → 552×768"]
    rot --> pack["Column-Major 4 bpp Packer (211,968 B)"]
    pack --> pkts["512 × AC 02 Packets (418 B each)"]
    canvas --> orig["Original Background Bitmap"]
    overlays --> orig
```

- **Why composite text & emojis *before* dithering?** Drawing text, **emojis**, and foreground design overlays onto the adjusted full-color background *before* a single `EInkDitherer.quantize(...)` pass lets colorful emojis and stickers dither naturally into the 6-color E-Ink palette instead of being flat-thresholded. Matching exact hardware palette text colors to the active quantization palette keeps pure text sharp with zero error bleeding, while halving quantization work (1 pass instead of 2).
- **Decoupled Live Photo Pan/Zoom:** During active drag/pinch gestures on `EInkBezelCanvas`, the GPU `graphicsLayer` transform applies **only** to the photo background layer while text and foreground design overlays remain pinned independently at their canvas coordinates; on finger lift, the settle pass re-composites and dithers.
- **Compare Original Parity:** Text, emoji, and foreground design layers are also drawn onto the un-dithered `originalCroppedBitmap` in true sRGB colors so toggling **Compare Original** never hides user-added overlays.
- **Interactive Framing & Exact Selection Bounds:**
  - `MainActivity` runs a `snapshotFlow().conflate()` fast half-res preview loop (never cancelled mid-frame) followed by a `140ms`-debounced full-resolution settle render, JSON save, and `.thumb.png` cache write (zero disk I/O during drag frames).
  - The orange selection outline and tap hit target measure the exact same `StaticLayout` parameters as `EInkPreviewRenderer.drawTextLayer` for 1:1 visual alignment.
- **Focused Select-to-Inspect Modes:** Selecting either a text layer, the image/background canvas, or a foreground design overlay hides the top **Studio | Slideshow** tab bar and the docked Studio bottom toolbar, placing only the active element's properties and a **Done (`✓`)** button in the scrollable lower area.
- **Non-Destructive Background Photo Replacement:** `StudioViewModel.replaceBackgroundPhoto` swaps only the underlying photo and resets `CropTransform` while preserving the slide UUID, label, orientation, slideshow position, and all text/image/shape overlays (automatically switching default `CRISP_GRAPHIC` signboard adjustments to `PHOTO_CALIBRATED`, while preserving user adjustments on existing photo slides). In `MainActivity.importSingleUriIntoStudio(uri, replaceExisting = true)`, the new photo is decoded via a temporary file (`<slide-uuid>.tmp.jpg`) before atomically replacing `<slide-uuid>.jpg` so failed decodes never corrupt the existing slide; incoming `ACTION_SEND` / `ACTION_VIEW` share intents pass `replaceExisting = false` to always open as a fresh slide.
- **Slideshow Full-Screen & Grid Rendering Parity:**
  - `FullscreenSlideshowViewer` accepts an `onRenderSlide` callback wired to `MainActivity.renderFullSlidePreview(...)`, rendering each slide at full display resolution (`previewScaleDivisor = 1`) through `EInkPreviewRenderer.render(...)` (reusing `renderedResult.previewBitmap` immediately if already settled in Studio). It pre-renders immediate neighbors for smooth swiping, bounds memory on large queues (`> 8` slides) by retaining a ±2 window around the active page, and uses `EInkBezelCanvas`'s exact `BoxWithConstraints` inner aspect-ratio math with `ContentScale.FillBounds`.
  - Grid thumbnails (`<slide-uuid>.thumb.png`) are written at `276px` short edge (`276×384` / `384×276`) with nearest-neighbor scaling (`filter = false`) so 6-color dithering stays crisp, generated on Studio settle and batch photo import (`importMultipleUrisIntoSlideshow`), and auto-upgraded in `refreshQueueThumbnails` whenever a slide's cached thumbnail is missing or legacy (`< 276px`).
- **Adaptive Launcher Icon:** Borderless VectorDrawable (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`) using the exact splash screen palette (`#0F1316`, `#F0ECE1`, `#DFB456`, `#C8614B`, `#678E75`, `#4A79A5`, `#3A648E`, `#1C2327`).
- **Bundled Multilingual Fonts (`:feature-studio/res/font/`):**
  - `dela_gothic_one.ttf` (**Meme** — EN + full JP)
  - `noto_sans_jp_bold.ttf` (**Clean** — EN + full JP)
  - `shippori_mincho_bold.ttf` (**Serif** — EN + full JP)
  - `m_plus_rounded_1c_bold.ttf` (**Cute** — EN + full JP)
  - System `Typeface.MONOSPACE` with Android CJK fallback (**Mono**)

---

## 4. BLE Protocol & Multi-Display Upload Engine (`:core-ble`)

To keep BLE reliable and 100% testable without hardware, `:core-ble` defines a minimal `BleTransport` interface:

```kotlin
interface BleTransport {
    suspend fun connect(address: String): Int // returns negotiated MTU
    suspend fun writeWithResponse(payload: ByteArray)
    val notifications: Flow<ByteArray>
    suspend fun disconnect()
}
```

- **`InkCardProtocol(transport)`** implements:
  - `queryCapabilities(mode, index)` → `AC 20 CA 04 00 <mode> <hi> <lo>` → parses `width`, `height`, `battery`, `stored`, `maxImages`, `isBusy`.
  - `waitUntilReady()` → polls `AC 2F CA` until `AC 2F CA 00`.
  - `uploadSingleImage(packedBytes, onProgress)` → `AC 20 CA (mode=0)` → `AC 2F CA` → 512 × `AC 02` (Write With Response) → awaits `91 02 00`.
  - `uploadSlideshow(slides.take(6), intervalSec, onProgress)` → `AC 21 CA` → loops `i = 0..N-1` (`mode=2, idx=i`) → `AC 22 CA 02 <hi> <lo>` (clamped `30..65535`).
  - `stopSlideshow()` → `AC 21 CA`.
  - `clearDisplay(display, whitePackedBytes)` → `AC 21 CA` followed by uploading a solid all-white frame (`EInkPalette` index `1`).
  - `renameDevice(newName)` → implemented (`AC 30 CA 0B <11 UTF-8 bytes, space-padded>`) in `InkCardProtocol` and verified via `scripts/rename_device.py`, but **ignored with no ACK** on live `inkcard-A0-6` hardware; UI uses instant local nicknames instead.
- **`MultiDisplayUploadCoordinator` + `BleUploadService` (Foreground Service):** `BleUploadService` (`foregroundServiceType="connectedDevice"`) hosts the upload coroutine so transfers continue uninterrupted if the user switches apps or locks the phone, updating a live progress notification and stopping itself immediately on completion or failure. Because the display sends `91 02 00` right before its **~22-second physical screen flash**, `MultiDisplayUploadCoordinator` disconnects safely and emits `UploadState.Refreshing(displayName, currentSlide, totalSlides, remainingSeconds)` for a live 22-second countdown (`Cancel` hidden/disabled in both `ReviewAndUploadSheet` and notification). All single-image, slideshow (with per-slide `0°`/`180°`/`90° CW`/`90° CCW` rotation packing via `ColumnMajorPacker.pack4bppWithOrientation`), **Play Stored Slides** (`UploadPayload.PlayStoredSlideshow` — queries `AC 20 CA` for `storedImages >= 2` and sends `AC 22 CA` without re-uploading), **Color Test Card**, and **Clear Display** (`UploadPayload.ClearDisplay`) actions route through the single active-target `ReviewAndUploadSheet` targeting the display selected in the top-right pill (per-display remembered mounting direction picker for Portrait/Upside-Down and/or Landscape Left/Right; auto-closes 5 seconds after completion; dismissal locked while active). Display labels resolve via `DisplayProfile.displayIdentity()` (MAC-first without redundant model name alongside the MAC address).

---

## 5. Unit Testing Strategy

Every non-UI module has fast, deterministic JVM unit tests (`./gradlew testDebugUnitTest`):

| Module | Test Suite | Key Test Cases |
| --- | --- | --- |
| `:core-model` | `ModelValidationTest` | Interval clamping (`< 30` → `30`, `> 65535` → `65535`); active-6 vs. Standby slicing (`slides.take(6)`); JSON round-trip of `Project` including `TextLayer` rotation/color/font. |
| `:core-eink` | `EInkPaletteTest` | Nearest color distance for `SRGB` & `CALIBRATED` palettes; hardware nibble mapping (`Green -> 0x6`, `Blue -> 0x5`, `0x4` unused). |
| `:core-eink` | `ColumnMajorPackerTest` | Exact `211,968`-byte output size; even `y` in high nibble & odd `y` in low nibble; column-major `x = 0..551` order; `512` exact `AC 02` packets of `418` bytes with big-endian `seq` `0x0000..0x01FF`. |
| `:core-eink` | `DitherAndOptimizerTest` | Deterministic Floyd-Steinberg & Atkinson outputs on synthetic gradients; `cC()` preserves pure primary/BW pixels untouched; zero out-of-bounds crashes. |
| `:core-ble` | `InkCardProtocolTest` | Uses `FakeBleTransport` to verify full single upload (`AC 20 CA` → `AC 2F CA` retry when `01` busy → 512 × `AC 02` → `91 02 00`), slideshow upload (`AC 21 CA` → `N` slides in `mode=2` → `AC 22 CA`), rejection handling (`AC 22 CA 01`), and timeout errors. |
| `:core-ble` | `MultiDisplayCoordinatorTest` | Uploads sequentially to 2+ displays, reports per-display progress, and reports partial failure cleanly if Display 2 disconnects. |
| `:core-storage` | `ProjectRepositoryTest` | Atomic auto-save to temp directory, rename, duplicate (new UUIDs + copied slides), delete, unlimited slide persistence, and unnamed-draft guard state transitions (`hasUnsavedUnnamedWork()`). |
| `:feature-studio` | `StudioViewModelTest` | Adding/moving/pinch-scaling/rotating/deleting `TextLayer`, `ImageLayer`, and `ShapeLayer`, `0°` magnetic rotation snap, undo/reset crop, non-destructive background photo replacement (preserving overlays, orientation, and slide identity), and auto-save trigger only for named projects. |

---

## 6. Android Permissions & Manifest Requirements

Tinta follows **strict least-privilege** permissions — **no storage/gallery permissions** and **no internet permission** (100% offline!).

### Permission Matrix by Android Version

| Feature | Android 13–15 (API 33–35) | Android 12 (API 31–32) | Android 8–11 (API 26–30) | Why / Notes |
| --- | --- | --- | --- | --- |
| **BLE Scanning** | `BLUETOOTH_SCAN` (`neverForLocation`) | `BLUETOOTH_SCAN` (`neverForLocation`) | `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION` | `neverForLocation` avoids requesting Location permission on Android 12+! |
| **BLE Connecting & Uploading** | `BLUETOOTH_CONNECT` | `BLUETOOTH_CONNECT` | `BLUETOOTH` | Required at runtime on Android 12+ before GATT connect. |
| **Pick Photos (Studio / Slideshow)** | **None** | **None** | **None** | Uses Android Jetpack **Photo Picker** (`PickVisualMedia` / `PickMultipleVisualMedia`), which grants scoped read access with zero permissions! |
| **Receive Shared / "Open With" Images** | **None** | **None** | **None** | OS grants temporary `FLAG_GRANT_READ_URI_PERMISSION` on `ACTION_SEND`, `ACTION_SEND_MULTIPLE`, and `ACTION_VIEW` (`image/*`); Tinta copies the image into app-private storage immediately. |
| **Background BLE Upload** | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS` *(optional)* | `FOREGROUND_SERVICE` | `FOREGROUND_SERVICE` | Keeps BLE uploads running if the user switches apps or locks the screen; stops automatically when done. Only `POST_NOTIFICATIONS` prompts on Android 13+ (optional). |
| **Keep Screen Awake During Upload** | **None** | **None** | **None** | Uses `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` only while an upload is active (no `WAKE_LOCK` permission needed; OS clears it automatically when leaving foreground). |
| **Internet / Network** | **Not requested** | **Not requested** | **Not requested** | 100% local, offline-first app. |

### Required Manifest Hardware & Intent Declarations
- `<uses-feature android:name="android.hardware.bluetooth_le" android:required="true" />`
- `MainActivity` `launchMode="singleTop"` with intent filters for:
  - `ACTION_MAIN` / `CATEGORY_LAUNCHER`
  - `ACTION_SEND` (`mimeType="image/*"`)
  - `ACTION_SEND_MULTIPLE` (`mimeType="image/*"`)
  - `ACTION_VIEW` (`mimeType="image/*"`)
- **Runtime Permission UX:**
  - Requested **only** when entering **Find Your Display** or tapping **Scan / Upload** (never nagging before the user sees Tinta).
  - If Bluetooth is turned off, prompts gently with Android's `ACTION_REQUEST_ENABLE` dialog.
  - If permission is denied, clearly explains *"Tinta needs Nearby Devices permission to find and upload to your E-Ink display"* with a one-tap **Open Settings** button while still allowing offline editing in Studio.
