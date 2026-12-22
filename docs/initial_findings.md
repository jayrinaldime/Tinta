# MemoInk (`com.gdsid.tableCard` v1.0.53) — Initial Findings

Initial static analysis of `MemoInk_1.0.53_APKPure.xapk` for interoperability with **`inkcard-A0-6`** Bluetooth E-Ink displays.

## App Overview
- **Package:** `com.gdsid.tableCard`
- **Version:** `1.0.53` (`versionCode: 1053`)
- **SDK Levels:** `minSdk 24`, `targetSdk 36`
- **Framework:** **uni-app (DCloud / Weex)**
  - Native libraries (`config.arm64_v8a.apk`) include `libweexcore.so`, `libweexjss.so`, `libuts-runtime.so`.
  - Java/Android sources were decompiled with `jadx` into [`src_apk/decompiled/`](../src_apk/decompiled/) (5,332 classes processed, 20 minor decompilation errors).
  - The main BLE discovery, parsing, and protocol logic lives in plain JavaScript inside [`src_apk/www/assets/apps/__UNI__FD02DD7/www/app-service.js`](../src_apk/www/assets/apps/__UNI__FD02DD7/www/app-service.js) (~1.9 MB).

## Device Matching
- Badge/card displays are matched by Bluetooth name containing:
  - `INKCARD`
  - `IOT`
  - `XIAO` (or `inkcard-a3` specifically for the `xiao` protocol path)
  - `/MEMOINK.*(?:7\.?09|13\.?3)/`
- Local device MAC addresses for our two `inkcard-A0-6` units are stored only in gitignored `.env` (`INKCARD_MAC_1`, `INKCARD_MAC_2`).

## BLE GATT UUIDs Found in `app-service.js`

| Role / Group | UUID | Notes |
| --- | --- | --- |
| Primary Display Service (candidate) | `0000FFF0-0000-1000-8000-00805F9B34FB` | Characteristics `0000FFF1`, `0000FFF2` |
| Secondary Display Service (candidate) | `0000F000-0000-1000-8000-00805F9B34FB` | Characteristic `0000F001` |
| Nordic UART Service (NUS) | `6E400001-B5A3-F393-E0A9-E50E24DCCA9E` | Characteristics `6E400002`, `6E400003` |
| Device Information Service (DIS) | `0000180A-0000-1000-8000-00805F9B34FB` | Firmware Rev `00002A26`, Software Rev `00002A28` |
| Nordic DFU | `0000FE59-0000-1000-8000-00805F9B34FB` | Control/Packet `8EC90001`, `8EC90002` |
| MCUboot / SMP (`xiao` check) | `8D53DC1D-1DB7-4CD3-868B-8A527460AA84` | Characteristic `DA2E7828-FBCE-4E01-AE9E-261174997C48` |
| Telink OTA | `00010203-0405-0607-0809-0A0B0C0D1919` | Characteristic `00010203-0405-0607-0809-0A0B0C0D2B12` |

## Advertisement Parsers (`app-service.js` ~offset `1019400–1020700`)

Two main manufacturer-data parsers exist:

### 1. `sdk` Format (`gS`)
Triggered when `data[n] == 0x91` (`145`), `data[n+1] == 0x00`, and `data[n+11] == 0x19` (`25`):
- `MAC`: `data[n-6 .. n-1]` (6 bytes)
- `screenType`: `data[n+2]` (`0` = dual screen)
- `colorType`: `data[n+3]`
- `width`: `(data[n+4] << 8) | data[n+5]`
- `height`: `(data[n+6] << 8) | data[n+7]`
- `transferBytes`: `(data[n+8] << 8) | data[n+9]`
- `battery`: `data[n+10]`

### 2. `inkcard-reversed` Format (`fS`)
Triggered when `data[n] == 0x91` (`145`), `battery <= 100`, `colorType` is valid, and either dimensions are in `(0, 2000]` or `data[n+7..n+8] == [0x0F, 0x7E]`:
- `battery`: `data[n-8]`
- `height`: `(data[n-6] << 8) | data[n-7]` (little-endian)
- `width`: `(data[n-4] << 8) | data[n-5]` (little-endian)
- `colorType`: `data[n-3]`
- `screenType`: `data[n-2]` (`0` = dual screen)
- `MAC`: `data[n+1 .. n+6]` (reversed byte order unless matched to `expectedMac`)

### Color Type Mapping (`mS`)

| `colorType` | `colorNum` |
| --- | --- |
| `0` | 2 |
| `1` | 3 |
| `2` | 4 |
| `4` | 6 |
| `8` | 7 |
| `16` | 6 |
| `32` | 4 |
| `48` | 6 |

### Firmware Version Helper (`yS` / `vS`)
Looks for marker bytes `0xB9 0x05` (`[185, 5]`), skips 6 bytes (MAC), and decodes 3 bytes as `v{b2}.{b1}.{b0}` (ignoring `0xFF`).

## Live-Verified Hardware (`Inkcard-A0-6`)

Confirmed on both configured `Inkcard-A0-6` units via `scripts/scan_devices.py` and `scripts/inspect_gatt.py` (read-only). Full per-device dumps: [gatt_device_1.md](gatt_device_1.md) (`INKCARD_MAC_1`) · [gatt_device_2.md](gatt_device_2.md) (`INKCARD_MAC_2`).

- **MTU:** `487`
- **Advertised Service UUID:** `0000dd0a-0000-1000-8000-00805f9b34fb`
- **Manufacturer Data:** Company ID `0x0F7E` (26-byte payload)
  - `[0..5]`: forward MAC address
  - `[6..7]`: `91 20` (variant of the `91 00` `sdk` marker)
  - `[8]`: `01` (`screenType`)
  - `[9]`: `04` (`colorType` = 6 colors)
  - `[10..11]`: `02 28` (`552` BE)
  - `[12..13]`: `03 00` (`768` BE)
  - `[14]`: battery candidate (`0x4B` = 75, `0x60` = 96 across the two units)
  - `[15..24]`: `01 00 04 00 06 01 00 00 00 00`
  - `[25]`: `19` (same trailing marker as `sdk` format)
- **Live GATT Services (identical on both units):**
  1. **Nordic UART Service** — `6e400001-b5a3-f393-e0a9-e50e24dcca9e`
     - `6e400002-b5a3-f393-e0a9-e50e24dcca9e` — `write-without-response`, `write` (RX: host → display)
     - `6e400003-b5a3-f393-e0a9-e50e24dcca9e` — `notify` + CCCD `0x2902` (TX: display → host)
  2. **MCUboot / SMP Service** — `8d53dc1d-1db7-4cd3-868b-8a527460aa84`
     - `da2e7828-fbce-4e01-ae9e-261174997c48` — `notify`, `write-without-response` + CCCD `0x2902` (OTA / SMP)

Both units did **not** expose `0000FFF0`, `0000F000`, `0000180A` (DIS), or `0000FE59` (Nordic DFU). This confirms `Inkcard-A0-6` uses the **NUS (`6e400001`) + SMP (`8d53dc1d`)** protocol path (`xiao` protocol check in `app-service.js`).

## Bluetooth Name Change Command (`app-service.js` ~offset `1080050`)

Yes — the app supports renaming the display's advertised Bluetooth name (**1–11 UTF-8 bytes**):

- **`xiao` / NUS (`6e400001`) — applies to `Inkcard-A0-6`:**
  - **Packet (15 bytes):** `AC 30 CA 0B <name padded with 0x20 spaces to 11 bytes>`
  - **Write type:** `write` (with response) on `6e400002`
  - **Notify ACK (on `6e400003`, 5.5 s timeout):** `AC 30 CA <status>` — `0x00` = success, otherwise rejected
- **Legacy non-`xiao` variant:**
  - **Packet:** `AC 07 <len> <name bytes> CA` (`writeNoResponse`)
  - **Notify ACK:** `91 07 <status> 19` — `0x00` = success

> **Compatibility note:** The official MemoInk app filters scan results by device name (`INKCARD`, `IOT`, `XIAO`, `MEMOINK`). If you still want to use the official app, keep `Inkcard` in the 11-byte name (for example, `Inkcard-1` / `Inkcard-2`).

## Next Steps
1. Document the exact `xiao` / NUS (`6e400001`) command framing, ACK responses, and image encoding/dithering pipeline from `app-service.js`.
2. Build a small Python test script in `scripts/` to query device info/battery and push a test image.
