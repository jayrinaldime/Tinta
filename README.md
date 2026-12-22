<p align="center">
  <img src="docs/assets/tinta_icon.svg" alt="Tinta app icon" width="128" height="128" />
</p>

# Tinta

**Tinta** (`tinta.jayrinaldi.me`) is a native Kotlin + Jetpack Compose Android companion app for 6-color E-Ink displays (`552 × 768` px, Bluetooth Low Energy).

Pick photos directly from your phone, frame them with smooth GPU-accelerated pinch-to-zoom and pan, add multilingual text and emojis, inspect a true-to-hardware 6-color dithered preview before sending anything, save reusable slideshow projects locally, and upload to one or more displays over BLE.

---

## Supported Devices

| Model | Resolution | Colors | Slideshow Slots | Connectivity |
| --- | --- | --- | --- | --- |
| `inkcard-A0-6` | `552 × 768` px (portrait) | 6-Color E-Ink (Black, White, Yellow, Red, Green, Blue) | Up to 6 active (`30s`–`18h 12m 15s`) | Bluetooth Low Energy (NUS) |

<p align="center">
  <img src="docs/assets/tinta_splash.png" alt="Tinta on a 6-color E-Ink display mockup" width="280" />
</p>

---

## Key Features

- **Studio Editor**
  - Direct pinch-to-zoom, pan, rotate (`90°`), and double-tap reset inside an exact `552 × 768` physical E-Ink bezel frame.
  - Smooth 60/120 FPS live gestures (`graphicsLayer`) paired with a conflated two-pass renderer (fast interactive preview + full-resolution settle pass).
  - **Composite-first 6-color dithering:** Photos, text, and **emojis** are composited before a single dithering pass (`Vibrant` calibrated Floyd-Steinberg, `Atkinson` adaptive optimizer, or `Crisp` exact sRGB) with collapsible Brightness, Contrast, and Saturation sliders.
  - **Compare Original** toggle showing the un-dithered photo alongside all user-added text and emojis.
- **Multilingual Text & Meme Overlays**
  - Bundled offline fonts supporting English and full Japanese: **Meme** (*Dela Gothic One*), **Clean** (*Noto Sans JP Bold*), **Serif** (*Shippori Mincho*), **Cute** (*M PLUS Rounded 1c*), and **Mono**.
  - Drag to move, pinch to resize, free rotation handle with `0°` snap, custom color picker, and **Outline / Pill / Plain** styles.
  - Focused editing mode keeps the canvas full size and moves text controls to the lower part of the screen, with pixel-exact selection bounds.
- **Unlimited Slideshow Queue**
  - Store any number of photos per project (top 6 active slots upload; extras wait in **Standby**).
  - Press-and-hold drag-to-reorder with haptic feedback, non-destructive **Edit** back in Studio, **Switch Every** picker (`30s`–`18h 12m 15s`), and a swipeable **Full-Screen** preview with Auto-Play.
- **Saved Projects (100% Local & Offline)**
  - Pure filesystem + JSON storage (`project.json`, `slideshow.json`, `slides/<uuid>.json`) — no database, no accounts, no cloud.
  - Visual thumbnail strips, instant **`Untitled`** new projects, Copy, Rename, swipe-left Delete with confirmation, unnamed-draft guard, and automatic restore of your last opened project on relaunch.
- **Multi-Display Management & Reliable BLE Upload**
  - Manage multiple compatible E-Ink frames with battery status, local nicknames (tap-to-rename), swipe-left delete (protected on the currently selected display), **Color Test Card**, and **Clear Display** (clears stored slides + uploads an all-white screen).
  - **Review & Upload** sheet supports selecting multiple compatible displays (`Select all` / `Clear all` + live counter) and runs in a short-lived `connectedDevice` foreground service with a live progress notification and non-cancellable **~22-second refreshing countdown**.
- **Share & "Open With" Support**
  - Receive single (`ACTION_SEND`, `ACTION_VIEW`) or batch (`ACTION_SEND_MULTIPLE`) images from Gallery/Photos on both cold and warm launches.

---

## Privacy & Permissions

Tinta follows strict least-privilege design:
- **Zero** storage or gallery permissions (uses Android's system Photo Picker and scoped URI grants).
- **Zero** internet permission (100% offline).
- **BLE + optional foreground notification** only (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`).

---

## Build & Verify

```bash
export ANDROID_HOME=/path/to/Android/sdk
export JAVA_HOME="/path/to/JDK"

cd android
./gradlew clean testDebugUnitTest ktlintCheck lintDebug assembleDebug
```

Debug APK output: `android/app/build/outputs/apk/debug/app-debug.apk`

---

## Module Structure

| Module | Purpose |
| --- | --- |
| `:app` | App shell, launcher icon & splash, navigation, Saved Projects drawer, Review & Upload sheet, Share/Open-With router |
| `:core-model` | Pure Kotlin domain models & validation |
| `:core-eink` | 6-color palettes, image adjustments, dithering, column-major 4 bpp packer, packet framing |
| `:core-storage` | Atomic filesystem + JSON persistence for projects, drafts, and display profiles |
| `:core-ble` | BLE scanner, GATT transport, protocol engine, multi-display coordinator, foreground upload service |
| `:feature-studio` | Framing canvas, text/meme overlays, presets, tune controls, E-Ink preview renderer |
| `:feature-slideshow` | Unlimited queue grid, drag-to-reorder, interval picker, full-screen viewer |
| `:feature-displays` | First-run display setup, display status pill, Displays bottom sheet |

---

## Documentation

- [Product Requirements Document (PRD)](docs/android_app_prd.md)
- [Architectural Design & File Schemas](docs/android_architecture.md)
