# Feature: Image Encoding & BLE Upload (`Inkcard-A0-6`)

## Goal
Understand and document how **MemoInk (`com.gdsid.tableCard` v1.0.53)** prepares, encodes, frames, and uploads images to **`Inkcard-A0-6`** over Nordic UART (`6e400001`), then verify it by pushing a test image to one of our live displays.

## Verified Hardware Constraints
- **Resolution:** `552 × 768` px
- **Color Mode:** `colorType = 4` (6 colors)
- **Raw 4 bpp size (expected):** `552 × 768 / 2 = 211,968` bytes
- **Packet content size:** `414` bytes (`0x019E`) → `512` packets exact (`211,968 / 414 = 512`)
- **Transport:** Nordic UART Service (`6e400001`) — write `6e400002`, notify `6e400003` (`MTU: 487`)
- **Fast Send Mode:** `True` (`0x01` in `AC 20 CA` response byte `[13]`)

## Scope / Checklist
1. [x] **Analyze image preparation & dithering in `app-service.js`:**
   - Exact 6-color RGB palette (`Zw`) and hardware nibble codes (`eS`: `[0, 1, 2, 3, 6, 5]`)
   - Column-major scan (`x = 0..551`, `y = 0..767`), 4 bpp packing (even `y` = high nibble, odd `y` = low nibble)
   - Added measured E-Ink `--palette calibrated` and `--photo` preset (`brightness=1.20`, `contrast=1.08`, `saturation=1.18`, Floyd-Steinberg dithering)
2. [x] **Analyze BLE upload handshake & framing in `app-service.js`:**
   - `AC 20 CA` mode/slot select → `AC 2F CA 00` ready poll → `512 × AC 02 <hi> <lo> <414B>` (`write-with-response`, `delay=0 ms`, ~18s) → auto-refresh + `91 02 00 19` ACK
3. [x] **Document findings:**
   - Recorded verified palette, calibrated RGB table, byte layout, pre-dither lift, and usage in [`docs/image_protocol.md`](../docs/image_protocol.md)
4. [x] **Build & verify Python uploader:**
   - Built [`scripts/upload_image.py`](../scripts/upload_image.py) (`--test-card`, `--image`, `--fit`, `--palette`, `--dither`, `--photo`)
   - Visually verified colors, orientation, calibrated shade chart, and dithered photo on both live `Inkcard-A0-6` displays
