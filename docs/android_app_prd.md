# Product Requirements Document (PRD): Tinta (Android)

**App Name:** **Tinta** *(independent third-party E-Ink companion app)*  
**Package ID:** `tinta.jayrinaldi.me`  
**Platform:** Android (Native Kotlin + Jetpack Compose, Material 3, Min SDK 37 / Target SDK 37)  
**Target Hardware:** `inkcard-A0-6` 6-color E-Ink display (`552 × 768` px, BLE Nordic UART Service)

---

## 1. Problem & Goal

The current Python CLI scripts (`scripts/upload_image.py`, `scripts/carousel.py`) prove the BLE protocol and produce much better photo rendering than the stock app, but they require a laptop, terminal commands, and trial-and-error cropping.

**Goal:** Build **Tinta**, a modern, tactile, independent Android companion app that lets the user pick photos directly from their phone, interactively pinch-to-zoom/pan/rotate them inside an exact `552 × 768` device frame, inspect a **true-to-hardware 6-color dithered E-Ink preview** before transmitting anything, save reusable **Slideshow Projects** locally on the phone (holding any number of photos, with the first 6 uploaded to the display), and upload any photo or saved project to **one or multiple E-Ink displays** on explicit user confirmation.

---

## 2. Core User Flows

### 2.1 Launch Splash, First-Run Display Detection & Empty Studio
1. **Tinta Launch Splash Screen:** Opening **Tinta** briefly shows a full-screen illustrated splash (`~1.2s` fade-out, [tinta_splash.png](assets/tinta_splash.png)) displaying the **Tinta** logo rendered directly on a cute 6-color E-Ink display frame showcasing its 6-color pigment art.
2. **First-Run Display Detection (When No Display Has Been Saved Yet):**
   - No OS Bluetooth pairing/bonding is required—the display uses direct BLE GATT connections.
   - Because framing and dithering depend on the display's exact screen dimensions and color palette, if **Tinta** hasn't connected to a display yet, it opens a clean **Find Your Display** screen before entering Studio.
   - Automatically scans for nearby compatible E-Ink displays over BLE.
   - On connecting, queries the hardware capabilities (`width × height`, color type, max slideshow slots — e.g., `552 × 768 · 6-Color · 6 slots`), lets the user optionally name the display (e.g., *"Desk Display"*), and remembers that display's BLE address & profile locally.
   - Includes a subtle fallback link (**"No display nearby? Use 552 × 768 (6-Color)"**) so users can still prepare photos offline if their display isn't nearby.
   - **Returning launches:** Once at least one display profile is saved locally, Tinta skips setup and opens directly into **Empty Studio** using the saved display's exact dimensions (works offline even when the display is out of range).
3. **Empty Studio on Launch:** Ready to pick a photo immediately (Android system Photo Picker — zero storage permissions required on Android 13+), framed to the detected display's exact aspect ratio.
4. **Scale, Pan & Rotate (Direct Gestures):** User pinches in/out directly on the `552:768` hardware bezel frame to zoom (`0.5×` – `6×`) and drags with one finger to pan — **no zoom slider UI**. Active pinch/pan runs smoothly on the GPU (`graphicsLayer`) at 60/120 FPS directly under the user's fingers and commits to the E-Ink renderer on lift. Double-tap the canvas (or tap Reset) to reset framing, and tap `90°` to rotate landscape photos.
5. **Text & Meme Overlays (English + Japanese / Multilingual + Emojis):**
   - Tap **Aa** in the Studio toolbar to add one or more text layers (e.g., top & bottom meme captions, Japanese notes, emojis, or labels).
   - **Focused Text Editing Layout:** Selecting a text layer keeps the E-Ink image canvas at **full size** and hides presets, **Tune**, **Slideshow**, **Review & Upload**, and the floating **Studio / Slideshow** bottom tab bar, placing the text controls cleanly in the lower part of the screen.
   - **Pixel-Exact Selection Outline:** The orange selection box and tap hit target match the rendered text's exact measured bounds (including font, line wraps, and `Outline`/`Pill` padding).
   - **Direct Gestures on Selected Text:**
     - **Move:** Drag with one finger to reposition anywhere on the `552 × 768` frame.
     - **Resize:** **Pinch in / pinch out** directly on the text to scale larger or smaller.
     - **Free Rotation:** Hold and drag the **top-right corner rotate handle (`↻`)** on the text selection box (drag left/right or around the center to rotate to any angle, with subtle snap at `0°`).
     - Tap outside to return to photo pan/zoom.
   - **Bilingual EN + JP Font Set (100% offline, bundled SIL OFL + Android CJK):**
     - **Meme** (*Dela Gothic One* / Ultra-Bold — heavy display weight supporting English + full Japanese Kanji/Kana)
     - **Clean** (*Noto Sans JP Bold* — crisp modern sans)
     - **Serif** (*Shippori Mincho* — editorial Japanese Mincho & Latin serif)
     - **Cute** (*M PLUS Rounded 1c* — friendly rounded style)
     - **Mono** (*Monospace* with JP fallback — clean label style)
   - **Color Picker & Readability Controls:** Clean **Color Picker** (quick 6-color E-Ink pigment swatches + full color wheel that previews live in E-Ink) plus **Outline** (classic meme black/white stroke), **Pill** (solid contrast box), or **Plain** style.
   - **Non-Destructive Project Persistence:** Every text layer (text content, `(x, y)` position, font size, rotation angle, font family, color, and Outline/Pill/Plain style) is saved alongside the photo crop and dithering settings inside the **Project** — so reopening a saved project lets you keep moving, rotating, recoloring, or editing your text anytime.
6. **Preview Dithering First (Composite-First Pipeline):** Before any BLE transfer happens, the app composites the adjusted photo, text layers, and **emojis** onto a full-color image *first*, then runs a **single** 6-color dither pass off the main thread (via a conflated two-pass loop: fast half-res preview during active edits + full `552 × 768` settle pass after `140ms`):
   - **Compare Toggle:** Instantly switch between **E-Ink Preview** and **Original Crop** (keeping all user-added text and emojis visible in true sRGB colors on top of the un-dithered photo).
   - **Physical Pigment Simulation:** Renders the quantized preview using the measured `INKCARD_MAC_1` pigment palette (`#2E2931`, `#BEC4C6`, `#CEC116`, `#90331F`, `#4A6452`, `#1651A6`) so the phone screen matches the actual physical E-Ink look.
   - **Processing Presets:**
     - **Photo (Vibrant)** *(Default)*: Calibrated palette + Floyd-Steinberg dithering + pre-dither lift (`brightness 1.20`, `contrast 1.08`, `saturation 1.18`).
     - **Adaptive (Atkinson)**: Port of the `cC()` adaptive E-Ink photo optimizer + Atkinson dithering (`75%` diffusion) + sRGB palette.
     - **Graphic / Text**: Exact sRGB palette, no dithering (crisp edges for cards/notes).
   - **Fine-Tuning Drawer:** Collapsible sliders for Brightness, Contrast, Saturation. Sufficient bottom scroll padding ensures **Slideshow** and **Review & Upload** always clear the floating bottom navigation pill even when **Tune** is expanded.
7. **Auto-Save (No Save Button Needed) & Relaunch Restore:**
   - Named projects **auto-save automatically** on every change (crop, text layers, dither preset, queue edits, interval) and when switching projects — no manual Save button in Studio or Slideshow.
   - **Remember Last Opened Project:** Relaunching **Tinta** automatically reopens the last selected project (while preserving any unsaved unnamed draft if one is open).
   - If the user has photos/edits in an **unnamed** draft and tries to switch projects or start a new one, the app shows a confirmation prompt: *"Leave unnamed project? Photos in an unnamed project won't be saved."* with **Name & Save First**, **Discard & Leave**, and **Cancel** options.
8. **Intentional "Review & Upload" Flow (with Refreshing Countdown):**
   - Nothing is ever uploaded automatically.
   - Tapping **Review & Upload** opens a clean confirmation sheet showing the final framed E-Ink preview, **Target Displays** multi-select checkboxes (single or multiple displays, with paired displays sorted first, **`Select all` / `Clear all`**, live **`X of Y selected`** counter, and short address suffixes like `45:28` when displays share a nickname), and estimated time (`~18 seconds` transfer per display) — with **zero technical/BLE jargon** — and a deliberate **Upload** action.
   - **Live Refreshing Phase (`~22s`):** Because the display sends its completion packet (`91 02 00`) right before physically flashing its E-Ink screen, **both Studio and Slideshow** (and **Clear Display**) transition cleanly into a non-cancellable **`Refreshing display (22s)...`** live countdown after disconnect, with the **Cancel** button removed from both the sheet and notification.
   - **Background Upload Continuity:** Active uploads run in a short-lived Android `connectedDevice` Foreground Service with a live progress notification (*"Desk Display · Uploading 3 of 6..."* → *"Refreshing display (22s)..."*), so you can switch apps or lock your phone without interrupting the transfer. The service stops automatically the instant the upload and refresh finish (zero idle battery usage) and also keeps the screen awake if Tinta stays open.

### 2.2 Saved Projects (Header Switcher) & Slideshow
1. **Top-Left Header → Saved Projects Drawer:**
   - Tapping the **top-left app/project title** (e.g., `Tinta ▾` or `Desk Vibes ▾`, featuring the [Tinta app icon](assets/tinta_app_icon.png)) opens the **Saved Projects** sheet listing all locally saved projects.
   - Each project card includes a **visual thumbnail strip (preview map)** showing every image in that project, its name, **target device dimensions badge** (e.g., `552 × 768 · 6-Color`), photo count, and interval.
   - **Tap a project** to load it immediately into Studio & Slideshow (auto-saving the current project if it's named; prompting *Name & Save* vs. *Discard & Leave* if the current draft is unnamed and has photos).
   - **Rename or Duplicate** any project directly from its card (Duplicate clones all slides, originals, and settings into a new project so you can make variations without starting over).
   - **Swipe-to-Delete with Confirmation:** Sliding a project card to the left reveals **Delete**; triggering it shows an explicit confirmation dialog (*"Are you sure you want to delete `<name>`?"*). If confirmed, the project is deleted. If no project is active (or none remain), the app opens an **Empty Studio**.
   - **New** immediately creates a fresh project named **`Untitled`** without prompting for a name (it can be renamed anytime from its card).
2. **Build & Manage Queue (Unlimited Photos · First 6 Upload):**
   - From Studio, tapping **+ Slideshow** adds the current cropped & dithered photo into the project's queue — **no hard limit** on how many photos a project can store.
   - Visual `2 × 3` gallery grid showing exact dithered thumbnails and order numbers (`01`, `02`, ...):
     - **Press-and-Hold Drag to Reorder:** Long-press any photo card (with subtle haptic feedback and lift animation) and drag it directly to any position in the queue — including dragging a Standby photo (`07+`) right into the active top 6 (`01`–`06`), with no left/right arrow clutter.
     - **Slots `01`–`06` (Active):** Highlighted with an active badge — these are the 6 photos that will be uploaded to the display.
     - **Slots `07+` (Standby):** Shown below a clear *"Standby · Drag into top 6 to upload"* divider so the user can keep extra photos in the project and effortlessly swap which 6 are displayed.
   - **Re-Edit Any Slide Non-Destructively:** Tap **Edit** on any slide card (or inside Full-Screen Preview) to load that slide right back into **Studio** with its original photo, crop, dithering settings, and editable text layers intact—changes auto-save straight back to that slide's JSON.
   - **Full-Screen Preview:** Tap **Full Screen** (or tap any photo in the grid) to view the slideshow full-screen inside the app — swipe left/right or toggle **Auto-Play / Pause** to preview the rotation before uploading.
3. **Switch Interval ("Switch Every"):**
   - Quick chips (`3 × 2` grid): `30s`, `5m`, `30m`, `1h`, `2h`, and **Custom**.
   - **Custom Picker:** Lets the user enter exact hours, minutes, and seconds, validated against hardware limits (**min `30s`**, **max `18h 12m 15s`** / `65,535s`, `uint16` BE).
   - Saved per project, with a clear hint noting that the display waits this long after each `~20s` screen refresh.
4. **Review & Upload (Single or Multiple Displays) & Stop:**
   - Inside the Slideshow tab, keep labels minimal and symmetrical: **Queue** header, **Switch Every** interval, and equal-width (`50/50`) **Stop** and **Review & Upload** buttons (matching Studio's **Review & Upload** wording).
   - **Multi-Device Target Picker:** In the **Review & Upload** confirmation sheet (for both Studio single photos and Slideshow projects), the user can check **one or multiple compatible displays** matching the project's target device dimensions & color count (e.g., multiple `552 × 768 · 6-Color` displays); displays with incompatible dimensions are clearly marked and disabled. For Slideshows with more than 6 photos, the app uploads **the first 6 photos** (`min(6, count)`) and clearly notes this in the confirmation sheet (*"Uploads first 6 of 9 photos"*).
   - **Stop:** Clears the saved slideshow and stops rotation on the selected display (keeping the currently displayed image on screen).

### 2.3 Displays Sheet (Top-Right Header Pill)
1. **Quick Status Pill (Persistent Top-Right Header):** Shows a miniature E-Ink display icon with a live connection dot, display name, and battery % (`Desk Display · 84% ▾`). Tapping it opens the **Displays** bottom sheet (no separate bottom tab needed).
2. **BLE Discovery & Multi-Display Support:**
   - Smooth single-list scrolling inside the Displays sheet with overscroll bounce disabled so swiping up never wiggles the sheet.
   - Scans for compatible nearby displays automatically when scanning is triggered; **already-saved displays are excluded** from **Nearby displays** so the list only shows new devices.
   - Lists saved displays with custom local nicknames, short address suffixes (e.g., `45:28`) when names match, and clear `"Offline profile"` labeling for unpaired entries.
   - **Tap-to-Rename (Local Nicknames):** Tapping the display name on the hero card opens a **Rename Display** dialog (any text/length, saved locally in `displays.json`). *(Hardware BLE rename commands `AC 30 CA` / `AC 07` were live-tested via `scripts/rename_device.py` and are ignored by `inkcard-A0-6` firmware.)*
   - **Swipe-Left to Delete Saved Displays:** Swiping any *non-selected* saved display left reveals **Delete** with confirmation (*"Remove display?"*). The **currently selected/active display cannot be deleted**.
3. **Display Status & Tools:**
   - Live display status: battery %, slideshow count (`3 / 6`), and panel status (`6-Color`).
   - **Color Test Card:** Built-in 6-color alignment & color check card.
   - **Clear Display:** Clears all saved slideshow images on the display (`AC 21 CA`) **and** uploads a solid all-white frame (`EInkPalette` index `1`), followed by the live `~22s` refreshing countdown.

### 2.4 Share & "Open With" from Other Android Apps
1. **Single Image (`ACTION_SEND` / `ACTION_VIEW`, `image/*`):** Sharing or opening a photo from Gallery, Google Photos, Chrome, or Files launches directly into **Studio** with that image loaded and live-dithered for E-Ink preview.
2. **Multiple Images (`ACTION_SEND_MULTIPLE`, `image/*`):** Sharing any number of photos at once imports **all** of them into the **Slideshow** queue (auto-fitted & dithered with the default preset). The first 6 are queued for display upload and any extras sit in Standby ready to be swapped in.
3. **Cold & Warm Launch Handling:** Works seamlessly whether the app is closed or already running (`onNewIntent`), respecting the unnamed-draft guard if needed.

---

## 3. Technical Specification (Verified Protocol)

| Parameter | Value |
| --- | --- |
| Display Resolution | `552 × 768` px (portrait) |
| Color Depth / Packing | 4 bpp, column-major (`x = 0..551`, `y = 0..767`), even `y` = high nibble, odd `y` = low nibble |
| Hardware Nibbles | Black `0x0`, White `0x1`, Yellow `0x2`, Red `0x3`, Green `0x6`, Blue `0x5` |
| Raw Payload Size | `211,968` bytes |
| BLE Service (NUS) | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` |
| Write / Notify UUIDs | Write `6e400002-...`, Notify `6e400003-...` |
| MTU | Request `517` (requires `>= 421`, hardware uses `487`) |
| Image Packets | `512` packets × `418` bytes (`[0xAC, 0x02, seq_hi, seq_lo, ...414B]`), **Write With Response** |
| Single Upload Flow | `AC 20 CA 04 00 00 00 00` → poll `AC 2F CA` until `00` → 512 × `AC 02` → wait `91 02 00` |
| Slideshow Upload Flow | `AC 21 CA` (clear) → for `i = 0..N-1` (`N = min(6, queue.size)`): `AC 20 CA 04 00 02 <hi> <lo>` → `AC 2F CA` → 512 × `AC 02` → `91 02 00` → `AC 22 CA 02 <sec_hi> <sec_lo>` |

---

## 4. Visual & UI Design Direction

- **Aesthetic:** *Modern Hardware Studio* — dark obsidian canvas (`#0E1013`) with subtle elevated cards (`#171A1F`), crisp hairline borders, warm paper-white hardware bezel around the live E-Ink preview, and restrained 6-color ink accents reflecting the physical pigments.
- **Brand Assets:** Borderless adaptive VectorDrawable **app icon** (refined pastel-styled ink droplet using the exact splash screen palette — warm cream `#F0ECE1`, ochre gold `#DFB456`, terracotta `#C8614B`, sage green `#678E75`, slate blue `#4A79A5` / `#3A648E`, charcoal `#1C2327` — centered on flat `#0F1316` with matching monochrome silhouette and no white border) and full-screen launch splash ([tinta_splash.png](assets/tinta_splash.png)), paired with a miniature E-Ink display icon in the top-right Display pill.
- **Tactile & Distraction-Free:** The `552 × 768` E-Ink display frame is the hero of the Studio screen. Secondary sliders live inside clean bottom sheets / expandable pills so framing and previewing feel effortless.
- **Navigation:** Ultra-clean 2-tab floating bottom navigation bar (**Studio** and **Slideshow** with live photo count badge), while the persistent top-left **Tinta / Project** button opens Saved Projects and the top-right **Display Pill** opens the Displays sheet from anywhere.

---

## 5. Non-Goals (v1)

- Cloud accounts, login, or remote image hosting (100% local, offline-first).
- Custom full-page HTML/vector graphic editor (v1 focuses on photos, movable/pinch-zoomable EN+JP text & meme overlays, and the built-in test card).
- Background scheduled auto-sync via WorkManager (can be added in v2 if desired).

---

## 6. Success Criteria

- Selecting a photo, zooming/panning, and seeing the updated 6-color dithered preview completes in **< 350 ms** on a mid-range Android phone.
- Single-image BLE upload completes reliably in **~18–22 seconds** with zero dropped packets (`91 02 00` ACK).
- Full 6-photo slideshow upload + interval configuration completes cleanly end-to-end and plays back in order on `inkcard-A0-6`.
