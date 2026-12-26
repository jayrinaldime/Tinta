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
3. **Empty Studio & Signboard Canvas on Launch:** Ready to start immediately with either a **Photo** (Android system Photo Picker — zero storage permissions required on Android 13+), a **Solid Color** background, or a **2–4 stop Color Gradient** background (for text-first desk signboards), framed to each slide's individual logical orientation (`552 × 768` portrait or `768 × 552` landscape).
4. **Scale, Pan & Single Docked Studio Bottom Bar (Decoupled from Text Overlays):** User pinches in/out directly on the hardware bezel frame to zoom (`0.5×` – `6×`) and drags with one finger to pan — **no zoom slider UI**. Active pinch/pan runs smoothly on the GPU (`graphicsLayer`) on the **photo layer only** so text and foreground design overlays stay pinned in place on the canvas.
   - **Docked Studio Bottom Toolbar (Thumb Zone):** Horizontally scrollable edit tools on the left (`Pick Photo`, `Background`, `Add Text`, `Image Overlay`, `Shapes`, `Portrait / Landscape` per-slide toggle, `Compare`) separated by a hairline divider from static icon-only **`New`**, **`Save`** (automatically hidden when editing a slide already in the slideshow since edits auto-save), and **`Upload`** buttons pinned on the right. Picking a photo while a slide is already loaded **replaces only the background photo** while preserving the slide's identity, orientation, and all foreground overlays (text, image, and shape layers).
   - **Safe New Canvas:** If the current canvas is blank, resets silently; if editing an existing Slideshow slide, auto-saves changes back to the Slideshow first before opening a fresh canvas; if non-blank and not in Slideshow, prompts the user that creating a new canvas will discard it (*Save & New* / *Discard & New* / *Cancel*).
5. **Focused Select-to-Inspect Editing (Text, Image/Background & Foreground Design Overlays):**
   - **Focused Image / Background Properties Mode:** Tapping the image/background canvas hides the top **`Studio | Slideshow`** tab bar and docked Studio bottom toolbar — displaying **Photo** header actions (**Change Photo**, **Rotate 90°**, **Reset Framing**) or **Solid / 2–4 Stop Gradient** background controls, **Vibrant / Atkinson / Crisp** presets, a floating **Tune** pop-up (Brightness, Contrast, Saturation), and a **Done (`✓`)** button in a compact lower dock. Tapping **Change Photo** (or the **Pick Photo** toolbar icon on any loaded slide) replaces only the background photo in place while keeping all text, shapes, image overlays, orientation, and slideshow position intact.
   - **Focused Text Editing Mode (EN + JP / Multilingual + Emojis):** Tap **Aa** to add text or tap an existing text layer to select it. Hides the top **`Studio | Slideshow`** tab bar and docked Studio bottom toolbar, showing text controls cleanly in the lower part of the screen:
     - Clear **Done (`✓`)** button to finish editing and an unmistakable **Delete (trash)** icon separated from **Done** (never an ambiguous `×`).
     - **Pixel-Exact Selection Outline:** Orange selection box and tap hit target match rendered text bounds; drag to move, pinch to resize, drag top-right `↻` handle to rotate (`0°` snap).
     - **Bilingual EN + JP Font Set (100% offline):** **Meme** (*Dela Gothic One*), **Clean** (*Noto Sans JP Bold*), **Serif** (*Shippori Mincho*), **Cute** (*M PLUS Rounded 1c*), and **Mono**.
     - **Customizable Text, Pill & Outline Colors:** Clean **Color Picker** (6 E-Ink pigment swatches + full color wheel) for **Text Color**, plus independent **Pill Background Color** when **Pill** is selected and independent **Outline Stroke Color** when **Outline** is selected.
   - **Foreground Design Overlays (v1.2 / Epic 10):** Keep 1 single background layer (Photo, Solid, or Gradient) and allow placing foreground image/design overlays (logos, transparent PNG stickers, QR codes) and basic vector shapes on top with the same select-to-inspect gestures and z-ordering.
   - **Non-Destructive Project Persistence:** Every background, text layer, and design overlay is saved in `slides/<uuid>.json` so reopening a project lets you keep editing anytime.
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
8. **Unified, Active-Target "Review & Upload" Flow (with Per-Display Mounting Direction & Refreshing Countdown):**
   - Nothing is ever uploaded automatically.
   - Tapping **Upload** (from **Studio** or **Slideshow**), **Play Stored Slides**, **Color Test Card**, or **Clear Display** opens the **same unified Review & Upload sheet** showing the final framed E-Ink preview, summary, optional switch interval, and **zero technical/BLE jargon** — always targeting the single display selected in the top-right header pill.
   - **4-Way Per-Display Mounting Direction:** For Studio and Slideshow uploads, the sheet shows clean single-line mounting buttons (**`Portrait`** / **`Upside-Down`** for portrait slides, **`Landscape Left`** / **`Landscape Right`** for landscape slides, or both rows when a slideshow mixes portrait and landscape slides) and remembers each display's physical mounting direction in `displays.json`.
   - **Locked While Active & 5-Second Auto-Close:** Once an upload or `~22s` refreshing countdown starts, the modal sheet blocks swipe-down, outside-scrim taps, and Back presses; once complete, it automatically dismisses after 5 seconds (or immediately on **Close**).
   - **Two-Line Upload Progress:** Inside the upload sheet, the progress card displays the target display name / MAC address on the first line and the status (`Connecting...`, `Uploading...`, `Refreshing display (22s)...`) on the second line underneath.
   - **Live Refreshing Phase (`~22s`):** Because the display sends its completion packet (`91 02 00`) right before physically flashing its E-Ink screen, **Studio, Slideshow, Color Test Card, and Clear Display** all transition cleanly into a non-cancellable **`Refreshing display (22s)...`** live countdown after disconnect, with the **Cancel** button removed from both the sheet and notification.
   - **Background Upload Continuity:** Active uploads run in a short-lived Android `connectedDevice` Foreground Service with a live progress notification (*"DD:45:28 · Uploading 3 of 6..."* → *"Refreshing display (22s)..."*), so you can switch apps or lock your phone without interrupting the transfer. The service stops automatically the instant the upload and refresh finish (zero idle battery usage) and also keeps the screen awake if Tinta stays open.

### 2.2 Saved Projects (Header Switcher) & Slideshow
1. **Top-Left Header → Saved Projects Drawer:**
   - Tapping the **top-left app/project title** (e.g., `Tinta ▾` or `Desk Vibes ▾`, featuring the [Tinta app icon](assets/tinta_app_icon.png)) opens the **Saved Projects** sheet listing all locally saved projects.
   - Each project card includes a **visual thumbnail strip (preview map)** showing every image in that project, its name, **target device dimensions badge** (e.g., `552 × 768 · 6-Color`), photo count, and interval.
   - **Tap a project** to load it immediately into Studio & Slideshow (auto-saving the current project if it's named; prompting *Name & Save* vs. *Discard & Leave* if the current draft is unnamed and has photos).
   - **Rename or Duplicate** any project directly from its card (Duplicate clones all slides, originals, and settings into a new project so you can make variations without starting over).
   - **Swipe-to-Delete with Confirmation:** Sliding a project card to the left reveals **Delete**; triggering it shows an explicit confirmation dialog (*"Are you sure you want to delete `<name>`?"*). If confirmed, the project is deleted. If no project is active (or none remain), the app opens an **Empty Studio**.
   - **New** immediately creates a fresh project named **`Untitled`** without prompting for a name (it can be renamed anytime from its card).
2. **Build & Manage Queue (Unlimited Photos · Per-Slide Orientation · First 6 Upload):**
   - From Studio, tapping the pinned **Save** icon adds a new slide to the project's queue — **no hard limit** on how many slides a project can store, and each slide keeps its own independent **Portrait** or **Landscape** orientation.
   - Visual 2-column gallery grid showing crisp E-Ink-rendered thumbnails (`276px` short edge, nearest-neighbor scaled to preserve 6-color dithering — generated for both Studio edits and batch-imported photos, with automatic upgrade of legacy/missing thumbnails) and order numbers (`01`, `02`, ...):
     - **Press-and-Hold Drag to Reorder:** Long-press any photo card (with subtle haptic feedback and lift animation) and drag it directly to any position in the queue — including dragging a Standby photo (`07+`) right into the active top 6 (`01`–`06`), with no left/right arrow clutter.
     - **Slots `01`–`06` (Active):** Highlighted with an active badge — these are the 6 slides that will be uploaded to the display.
     - **Slots `07+` (Standby):** Shown below a clear *"Standby · Drag into top 6 to upload"* divider so the user can keep extra slides in the project and effortlessly swap which 6 are displayed.
   - **Duplicate & Re-Edit Any Slide Non-Destructively:** Each slide card features two generous, evenly spaced icon-only buttons along the bottom edge: **Duplicate (`⧉`)** (clones the slide and its asset files right after the original) and **Edit (`✎`)** (loads that slide back into **Studio** in its own orientation with all edits auto-saving directly back to its JSON).
   - **Full-Screen Preview (1:1 Studio Canvas Parity):** Tap the **Full Screen (`⤢`)** icon in the docked Slideshow bottom bar (or tap any slide in the grid) to view the slideshow full-screen — each page renders at full display resolution (`552 × 768` portrait / `768 × 552` landscape) through the exact same E-Ink pipeline and physical bezel proportions as Studio Canvas (pre-rendering adjacent slides for smooth swiping), with icon-only previous, auto-play/pause, and next controls.
3. **Docked Slideshow Bottom Bar (`Switch Every`, New Slide, Full Screen, Play, Stop, Upload):**
   - Matches Studio's single bottom action bar geometry so the grid scrolls unobstructed all the way down:
     - **Left:** Compact **Switch Every** chip (e.g., `⏱ 30m` — opens the `3 × 2` preset & Custom H/M/S bottom sheet, clamped `30s`–`18h 12m 15s`), **New Slide** (switches to Studio with a fresh empty canvas), and **Full Screen (`⤢`)**.
     - **Right (pinned):** **Play (`▶`)** (plays or updates the switch interval on slides already stored on the display without re-uploading), **Stop (`■`)** (clears stored slideshow slots on the display), and **Upload (`↑`)** (uploads the first `min(6, count)` slides with each slide rotated for its own orientation and the display's saved mounting direction).

### 2.3 Displays Sheet (Top-Right Header Pill)
1. **Quick Status Pill (Persistent Top-Right Header):** Shows a miniature E-Ink display icon with a live connection dot, display label, and battery %. When no custom local label is set, displays the **last 3 MAC octets** (e.g., `DD:45:28 · 84% ▾`); when renamed, shows the custom label (`Desk Sign · 84% ▾`). Tapping it opens the **Displays** bottom sheet (no separate bottom tab needed).
2. **BLE Discovery & MAC-First Display Identity:**
   - Smooth single-list scrolling inside the Displays sheet with overscroll bounce disabled so swiping up never wiggles the sheet.
   - Scans for compatible nearby displays automatically when scanning is triggered; **already-saved displays are excluded** from **Nearby displays** so the list only shows new devices.
   - **MAC-First Default Naming:** Because `inkcard-A0-6` firmware ignores BLE rename commands, newly discovered and unnamed displays show their full **MAC address** as the primary title (e.g., `AA:BB:CC:DD:45:28`) with dimensions (`552 × 768 · 6-Color`) or signal strength (`Signal Strong/Good/Weak`) underneath — no redundant model name alongside the MAC address.
   - **Tap-to-Rename (Local Nicknames):** Tapping the display name on the selected saved display card opens a **Display Label** dialog (saved locally in `displays.json`). When renamed, the card stacks cleanly across three lines: **(1)** custom label, **(2)** MAC address, and **(3)** `552 × 768 · 6-Color · <battery>%` (omitting battery until read). Clearing the label reverts to the MAC address.
   - **Unified Expandable Saved Display Cards:** Instead of duplicating the active display in a separate hero card above the list, **Saved displays** renders each display once. Unselected cards stay compact with an outlined radio ring; tapping a saved display expands it in place (showing a checkmark, or a `Connected` / `Connecting…` pill while actively connected/connecting) and reveals the **Color Test** and **Clear** actions directly inside the card. Redundant `Saved` pills and `Slideshow` / `Panel` stat tiles are omitted since slideshow counts live in the Slideshow tab and `6-Color` is already on the spec line.
   - **Swipe-Left to Delete Saved Displays:** Swiping any *non-selected* saved display left reveals **Delete** with confirmation (*"Remove display?"*). The **currently selected/active display cannot be deleted**.
3. **Display Tools (Unified Upload Flow):**
   - **Color Test Card:** Routes through the unified **Review & Upload** sheet (preview + foreground transfer + `~22s` refreshing countdown) for the active display.
   - **Clear Display:** Routes through the unified **Review & Upload** sheet — clears all saved slideshow images on the display (`AC 21 CA`) **and** uploads a solid all-white frame (`EInkPalette` index `1`), followed by the live `~22s` refreshing countdown.

### 2.4 Share & "Open With" from Other Android Apps
1. **Single Image (`ACTION_SEND` / `ACTION_VIEW`, `image/*`):** Sharing or opening a photo from Gallery, Google Photos, Chrome, or Files launches directly into **Studio** as a new slide with that image loaded and live-dithered for E-Ink preview (never overwriting an already-open canvas).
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

- **Aesthetic:** *Warm Paper & Pastel Ink Studio (follows OS Light / Dark system theme — no in-app Appearance picker)* — tactile warm paper cream background (`#F6F2E9`), soft linen elevated cards (`#EDE7DA`), subtle warm hairline borders (`#DDD5C5`), charcoal ink typography (`#1C2327`), and muted pastel-ink accents lifted directly from the Tinta splash screen and app icon (**Slate Blue** `#4A79A5`, **Terracotta** `#C8614B`, **Ochre Gold** `#DFB456`, **Sage Green** `#678E75`), paired with a crisp framed E-Ink hardware bezel around the live preview.
- **Brand Assets:** Borderless adaptive VectorDrawable **app icon** (refined pastel-styled ink droplet using the exact splash screen palette — warm cream `#F0ECE1`, ochre gold `#DFB456`, terracotta `#C8614B`, sage green `#678E75`, slate blue `#4A79A5` / `#3A648E`, charcoal `#1C2327` — centered on flat `#0F1316` with matching monochrome silhouette and no white border) and full-screen launch splash ([tinta_splash.png](assets/tinta_splash.png)), paired with a miniature E-Ink display icon in the top-right Display pill.
- **Tactile & Distraction-Free:** The `552 × 768` E-Ink display frame is the hero of the Studio screen. Secondary sliders live inside clean bottom sheets / expandable pills so framing and previewing feel effortless.
- **Navigation:** Clean top segmented 2-tab switcher (**Studio** and **Slideshow** with live slide count badge) right beneath the persistent top-left **Project** button and top-right **Display Pill**, leaving the entire bottom edge free for a single thumb-zone action bar on both Studio and Slideshow. (A future vertical FAB menu deck concept is archived in [option5_vertical_fab_deck.md](ui_concepts/option5_vertical_fab_deck.md).)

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
