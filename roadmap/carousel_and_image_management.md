# Feature: Carousel / Slideshow & Stored Image Management (`Inkcard-A0-6`)

Understand and verify how **`Inkcard-A0-6`** stores multiple images, rotates them as a slideshow, and clears stored images.

## Findings from `app-service.js`
- **Maximum image count (`getXiaoCarouselMaxImages`):**
  - App-side cap is **`6` images** (`Math.min(6, Math.floor(maxImageCount))`, default `6`).
  - Special-case devices (`AI power bank`) are capped at **`2`**.
  - Carousel mode only allows **4-color** and **6-color** displays.
- **Slot & mode selection (`sendXiaoImagePackets`):**
  - `imageIndex` and `carouselMode=2` are **not** encoded in the `AC 02` packet header (`[0xAC, 0x02, <pkt_hi>, <pkt_lo>, ...payload]`).
  - Instead, before each image's packets are sent, the app sends `AC 20 CA 04 00 <mode> <idx_hi> <idx_lo>` (`mode=2` for carousel), waits for `AC 20 CA`, then polls `AC 2F CA` until `AC 2F CA 00`.
- **Bulk clear / delete command (`AC 21 CA`):**
  - Sends `AC 21 CA` (`[172, 33, 202]`), expects ACK `AC 21 CA ... 00`.
  - Used as `stage: "clearing"` at the start of `startFrameCarousel` (and also invoked after `AC 20 CA` in `queryXiaoDeviceInfo`).
  - **No single-image delete, list, or slot-read command** exists in `app-service.js`; replacing a subset requires clearing all and re-uploading.
- **Slideshow interval command (`AC 22 CA`):**
  - Sends `AC 22 CA 02 <sec_hi> <sec_lo>` (`uint16` BE, clamped `1..65535` seconds), expects ACK `AC 22 CA ... 00`.
  - `startFrameCarousel` enforces a minimum of **`180` seconds** (3 min) in the app.
  - Retried up to 5 times (1.5 s delay) if it times out.
- **Full `startFrameCarousel` sequence:**
  1. **Clear stored images:** `AC 21 CA` → wait for `AC 21 CA ... 00`
  2. **Upload each image `i = 0 .. N-1`:** `AC 20 CA 04 00 02 <hi> <lo>` → `AC 2F CA` → `AC 02` packets → `91 02 00`
  3. **Set interval:** `AC 22 CA 02 <sec_hi> <sec_lo>` → wait for `AC 22 CA ... 00`

## Live Findings (`INKCARD_MAC_1`)
- **`AC 20 CA` trailing bytes (`[14..19]`, not parsed by `app-service.js`):**
  - `[14..15]` (`uint16` BE): **Stored image count** — dropped from `00 04` (`4`) to `00 00` (`0`) after `AC 21 CA`.
  - `[16..17]` (`uint16` BE): **Max image count** — `00 06` (`6`).
  - `[18..19]` (`uint16` BE): `00 00` (unconfirmed; likely current carousel interval, current index, or reserved).
- **`AC 20 CA` mode/index probes:** `mode=0 idx=0` and `mode=2 idx=0, 1, 5, 6, 7` all returned the identical 20-byte response (does not echo selected mode/slot, and does not reject `idx >= 6` at this step).
- **`AC 2F CA`:** Returned `AC 2F CA 00` (ready).
- **`AC 21 CA` (bulk clear):** Returned `AC 21 CA 00`, reset stored image count `[14..15]` from `4` to `0`, and **did not change the currently displayed image** on the E-Ink screen.
- **Append behavior:** Uploading in `mode=0, idx=0` appended (`0/6 → 1/6 → 2/6`) instead of overwriting slot `0`.
- **Full 6-image carousel (`mode=2, idx=0..5`):** Cleared with `AC 21 CA`, uploaded 6 solid colors (Black, White, Yellow, Red, Green, Blue) in ~18–19 s each (`91 02 00 19`), `stored` went `0/6 → 6/6`.
- **`AC 22 CA` (interval):**
  - `10s` (`00 0A`) → `AC 22 CA 01` (**rejected**).
  - `30s` (`00 1E`) → `AC 22 CA 00` (**accepted** — well below the app's `180s` floor; `[18..19]` stayed `00 00`).
- **Observed playback:** Loops endlessly in upload order (`Black → White → Yellow → Red → Green → Blue → Black → ...`). Each E-Ink refresh takes **~20s**, then the device **waits `30s` after the refresh finishes** before advancing (~50s total per slide).

## Scope / Checklist
1. [x] Inspect `sendXiaoImagePackets` to confirm how `imageIndex` (`0..5`) and `carouselMode=2` are encoded (via `AC 20 CA`, not `AC 02`).
2. [x] Test `AC 21 CA` on live hardware (clears stored count to `0`, keeps currently displayed image).
3. [x] Test uploading 2+ images and setting `AC 22 CA` interval on one `Inkcard-A0-6` display (verified 6-image loop at `30s` dwell + `~20s` refresh; `10s` rejected; `[18..19]` stayed `00 00`).
4. [x] Check whether firmware enforces a max of 6 images during actual image upload (`[16..17]` reports `00 06`; uploading in `mode=0` when already at `6/6` still succeeded with `91 02 00 19` and kept `stored=6/6`). Exact minimum interval between `11..30s` remains optional.
5. [x] Add carousel support (`clear`, `upload`, `set-interval`) to [`scripts/carousel.py`](../scripts/carousel.py).
