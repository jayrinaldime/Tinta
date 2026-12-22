# Feature: Rename Bluetooth Advertisement Name (`Inkcard-A0-6`)

Provide a safe CLI script to rename each `Inkcard-A0-6` display's advertised Bluetooth name so both units are easy to tell apart during scans and connections.

## Known Protocol Details (`app-service.js` ~offset `1080050`)
- **Command (`xiao` / NUS `6e400001`):**
  - Write (with response) to `6e400002`: `AC 30 CA 0B <11 UTF-8 bytes, right-padded with 0x20 spaces>` (15 bytes total)
  - Valid length: **1–11 UTF-8 bytes**
- **ACK (notify on `6e400003`, 5.5 s timeout):**
  - `AC 30 CA <status>` — `0x00` = success, non-zero = rejected
- **Compatibility caveat:** The official MemoInk app filters scan results by names containing `INKCARD`, `IOT`, `XIAO`, or `MEMOINK`. Keep `Inkcard` inside the 11-byte name if you still want to use the official app (e.g., `Inkcard-1`, `Inkcard-2`).

## Scope / Checklist
1. [x] Add `scripts/rename_device.py` supporting `--target INKCARD_MAC_1|INKCARD_MAC_2` and `--name "<new name>"` (with `--probe` and `--verify-scan`).
2. [x] Validate UTF-8 byte length (`1..11`) and warn if the new name drops `Inkcard` (compatibility caveat).
3. [x] Test renaming one display on live hardware (`INKCARD_MAC_1` → `"Inkcard-1"`): capability handshake succeeded (`battery=98%, busy=False`), but `xiao_padded` (`AC 30 CA 0B`, with/without response), `xiao_unpadded`, and legacy `AC 07` all timed out with zero notification and a follow-up scan still advertised `Inkcard-A0-6`.
4. **Conclusion:** This `inkcard-A0-6` firmware revision does not support BLE hardware renaming; **Tinta** uses instant local display nicknames saved in `displays.json`.
