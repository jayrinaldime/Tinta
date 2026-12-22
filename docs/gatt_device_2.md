# GATT Profile — `Inkcard-A0-6` (`INKCARD_MAC_2`)

Read-only GATT inspection captured via [`scripts/inspect_gatt.py`](../scripts/inspect_gatt.py).

## Device Summary
- **Env Key:** `INKCARD_MAC_2` (actual MAC stored in gitignored `.env`)
- **Advertised Name:** `Inkcard-A0-6`
- **RSSI (at scan):** `-44 dBm`
- **Connection Status:** Connected (`MTU: 487`)
- **Advertised Service UUID:** `0000dd0a-0000-1000-8000-00805f9b34fb`
- **Manufacturer Data (`0x0F7E`, 26 bytes):**
  ```
  <MAC_2 (6B)> 91 20 01 04 02 28 03 00 4B 01 00 04 00 06 01 00 00 00 00 19
  ```
  - `[6..7]`: `91 20` (advertisement format marker)
  - `[8]`: `01` (`screenType`)
  - `[9]`: `04` (`colorType` → 6 colors)
  - `[10..11]`: `02 28` (`552` BE)
  - `[12..13]`: `03 00` (`768` BE)
  - `[14]`: `4B` (`75`, battery % candidate)
  - `[25]`: `19` (trailing marker)

## GATT Services & Characteristics

### 1. Nordic UART Service
- **Service UUID:** `6e400001-b5a3-f393-e0a9-e50e24dcca9e`

| Characteristic UUID | Properties | Role / Description | Descriptors |
| --- | --- | --- | --- |
| `6e400003-b5a3-f393-e0a9-e50e24dcca9e` | `notify` | Nordic UART TX (display → host) | `00002902-0000-1000-8000-00805f9b34fb` (CCCD) |
| `6e400002-b5a3-f393-e0a9-e50e24dcca9e` | `write-without-response`, `write` | Nordic UART RX (host → display) | — |

### 2. MCUboot / SMP Service
- **Service UUID:** `8d53dc1d-1db7-4cd3-868b-8a527460aa84`

| Characteristic UUID | Properties | Role / Description | Descriptors |
| --- | --- | --- | --- |
| `da2e7828-fbce-4e01-ae9e-261174997c48` | `notify`, `write-without-response` | SMP Characteristic (OTA / firmware) | `00002902-0000-1000-8000-00805f9b34fb` (CCCD) |

## Notes
- No `read`-property characteristics are exposed.
- Does **not** expose `0000FFF0`, `0000F000`, `0000180A` (Device Information Service), or `0000FE59` (Nordic DFU).
