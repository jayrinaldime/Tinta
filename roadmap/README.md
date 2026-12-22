# Roadmap

Planned features and reverse-engineering milestones for **MemoInk / `Inkcard-A0-6`**.

## Current State
- **Completed:**
  - XAPK extraction, `jadx` decompilation, and uni-app JS bundle (`app-service.js`) extraction
  - Live BLE discovery (`scripts/scan_devices.py`) and read-only GATT profiling (`scripts/inspect_gatt.py`, `docs/gatt_device_1.md`, `docs/gatt_device_2.md`)
  - Live capability query (`scripts/query_capabilities.py`): verified `552 × 768` px, 6 colors (`colorType = 4`), `packetContentBytes = 414`, `isFastSendMode = True`, battery % (`96%` / `75%`), plus trailing bytes `[14..15]` stored image count and `[16..17]` max image count (`6`)
  - **[Image Encoding & BLE Upload](image_encoding_and_upload.md)** — Verified `552 × 768` 6-color column-major 4 bpp format, `512 × AC 02` upload (`write-with-response`), calibrated E-Ink palette & `--photo` preset (`docs/image_protocol.md`, `scripts/upload_image.py`)
  - **[Carousel / Slideshow & Image Management](carousel_and_image_management.md)** — Live-verified `AC 21 CA` bulk clear (stops carousel without wiping screen), `AC 22 CA` interval (`30s` accepted / `10s` rejected), 6-image loop (~20s refresh + dwell), and CLI tool [`scripts/carousel.py`](../scripts/carousel.py)

## Remaining / Planned Features
- **[Rename Bluetooth Device](device_rename.md)** — CLI tool to rename each display's advertised Bluetooth name (`AC 30 CA 0B`, 1–11 UTF-8 bytes).
- **[Battery Level Monitoring](battery_monitoring.md)** — Read battery % for each display passively from `0x0F7E` advertisements or actively via `AC 20 CA`.
