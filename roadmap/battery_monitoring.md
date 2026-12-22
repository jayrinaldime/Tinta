# Feature: Battery Level Reading (`Inkcard-A0-6`)

Read and display battery percentages for both `Inkcard-A0-6` units — passively (no connection required) and actively via GATT.

## Verified Sources
1. **Passive (BLE advertisement `0x0F7E`, zero GATT connection):**
   - Byte `[14]` of the 26-byte manufacturer data payload matches the live GATT battery level (`0x60` = `96%` on `INKCARD_MAC_1`, `0x4B` = `75%` on `INKCARD_MAC_2`).
2. **Active (NUS `6e400001` capability query):**
   - Write `AC 20 CA 04 00 00 00 00` to `6e400002` (see `scripts/query_capabilities.py`).
   - Response byte `[12] & 0x7F` gives battery %, and bit 7 (`& 0x80`) indicates `isBusy`.
   - **Charging flag check (live-verified):** Observed both units charging to `100%` (`INKCARD_MAC_1`: `96% → 100%`, `INKCARD_MAC_2`: `74% → 94% → 100%`) — no charging indicator bit appears in `[12]` (`isBusy` stayed `False`) or trailing bytes `[18..19]` (`00 00`).
3. **Legacy fallback (untested):**
   - `AC 05 CA` (`threeSendBattery`) exists in `app-service.js` for older firmware.

## Scope / Checklist
1. Update `scripts/scan_devices.py` to decode and display the `91 20` `0x0F7E` advertisement format directly (including battery %, `552×768` resolution, and `colorType`).
2. Add a concise `--battery` / `scripts/get_battery.py` mode that reports both displays side by side (passive by default, `--active` to verify over GATT).
3. Optional: JSON output flag for future scripting / Home Assistant integration.
