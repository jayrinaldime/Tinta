# Tinta — Product Roadmap (v1.1+)

Post-v1.0 feature roadmap captured from real-world daily usage feedback and finalized into **Epics 07–10** (ordered for clean dependency flow).

---

## Locked-In Product Decisions
1. **Multi-Stop Gradients:** Support **2 to 4 color stops** with Vertical / Horizontal / Diagonal direction, previewed live through the 6-color E-Ink pipeline.
2. **Landscape Mode Scope:** **Per Project** (Portrait or Landscape, with Left/Right `90°` rotation option to match physical desk stand orientation).
3. **Safe New Canvas Behavior:**
   - **Blank canvas:** Silently discard and open the new canvas.
   - **Editing a Slideshow slide:** Automatically save changes back to the Slideshow queue first, then open the fresh canvas.
   - **Unsaved non-blank canvas (not in Slideshow):** Inform the user that creating a new canvas will discard the current one (with **Add to Slideshow & Start New**, **Discard & Start New**, and **Cancel**).
   - **Decoupled Photo Pan/Zoom vs. Text Overlays:** Panning or pinching the background photo in Studio must **not** move or scale text overlays with it — text layers remain fixed at their canvas coordinates during active photo gestures.
   - **Focused Image / Background Properties Mode (Matching Text Editing Mode):** Tapping the image/canvas in Studio enters focused image-editing mode — hiding the framing toolbar (`Pick photo`, `Add text`, `Rotate`, `Reset`, `Compare`), **+ Slideshow**, **Review & Upload**, and the floating **`Studio / Slideshow`** bottom tab bar, and displaying only the image/background properties in the lower area (**Vibrant / Atkinson / Crisp** presets, **Tune** sliders, and Solid/Gradient background controls) with a **Done (`✓`)** button to return to the clean default Studio view. Likewise, **Focused Text Editing Mode** also hides the framing toolbar so only the canvas and text properties are shown.
4. **MAC-First Display Naming:**
   - **Default (no custom label):** Full **MAC address** as primary title, **model name** (`inkcard-A0-6`) as secondary text in Displays sheet, Nearby scan list, and Review & Upload sheet.
   - **Compact top-right header pill (no custom label):** Show the **last 3 MAC octets** (e.g., `DD:45:28`) since the first 3 OUI octets are shared across identical hardware.
   - **Custom local label set:** Show custom label as primary title (including in the top-right pill), with MAC address and model name shown as secondary metadata.
5. **Unified Review & Upload Flow & Slideshow Button Fix:**
   - Fix the **Slideshow** `"Review & Upload"` button so the label is never cropped to `"Review"`.
   - In **Review & Upload** (both **Studio** and **Slideshow**), remove target display selection checkboxes — always upload directly to the **currently selected display shown in the top-right header pill** (displayed as a read-only target summary).
   - Route **Clear Display** and **Color Test Card** (from the Displays sheet) through the exact same **Review & Upload** sheet and foreground upload flow (preview of the white frame or 6-color test card + active display target summary → transfer progress → live `~22s` refreshing countdown) for 100% consistent upload UX everywhere in the app.
   - **Prevent dismissing the Upload sheet while active:** Lock the **Review & Upload** modal sheet against swipe-down, outside-scrim taps, and Back navigation while an upload or `~22s` refreshing countdown is in progress (dismissal is only allowed before starting, after completion/error, or via explicit **Cancel** during transfer).
6. **Warm Paper & Pastel Ink Light Theme:**
   - Transition Tinta from dark obsidian to a tactile **Warm Paper & Pastel Ink light theme** inspired directly by `tinta_splash.png` and `tinta_app_icon.png`: warm paper cream surfaces (`#F6F2E9` / `#EDE7DA`), charcoal ink typography (`#1C2327`), and muted pastel-ink accents (**Slate Blue** `#4A79A5`, **Terracotta** `#C8614B`, **Ochre Gold** `#DFB456`, **Sage Green** `#678E75`).
   - Replace hardcoded dark hex colors across all modules with semantic `MaterialTheme.colorScheme` tokens so future dark-mode support is clean and effortless.

---

## Planned Epics

| Epic | Focus | Primary Modules | Status |
| --- | --- | --- | --- |
| [Epic 07](../epics/epic-07-pastel-paper-theme/README.md) | Warm Paper & Pastel Ink Light Theme Refresh (plus System / Light / Dark mode switcher) | `:app`, `:feature-studio`, `:feature-slideshow`, `:feature-displays` | ✅ Done |
| [Epic 08](../epics/epic-08-signboard-studio-and-text-ux/README.md) | Signboard Studio (Solid & 2–4 Stop Gradients), Safe New Canvas, Text `Done`/Delete UX, Custom Pill/Outline Colors & Floyd-Steinberg Dither Fix | `:core-model`, `:core-eink`, `:core-storage`, `:feature-studio` | ✅ Done |
| [Epic 09](../epics/epic-09-landscape-mode-and-display-identity/README.md) | Per-Project Landscape Mode, MAC-First Display Identity & Streamlined Active-Target Review & Upload | `:core-model`, `:core-eink`, `:core-storage`, `:feature-studio`, `:feature-slideshow`, `:feature-displays`, `:app` | 📋 Planned |
| [Epic 10](../epics/epic-10-design-image-overlays/README.md) | Foreground Design Overlays — Image Overlays (Logos/Stickers/QR) & Basic Shapes (Fill + Border/Line Color) | `:core-model`, `:core-eink`, `:core-storage`, `:feature-studio` | 📋 Planned |
