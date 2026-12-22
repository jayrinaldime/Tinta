# `Inkcard-A0-6` Image Encoding & BLE Upload Protocol

Derived from `src_apk/www/assets/apps/__UNI__FD02DD7/www/app-service.js` (`bitmapToBytesForBadgeSixColor552x768`, `getProtocolPackets`, `sendXiaoImagePackets`).

## Hardware Display Parameters
- **Resolution:** `552 × 768` px (portrait)
- **Color type:** `4` (6 colors)
- **Raw image payload:** `552 × 768 / 2 = 211,968` bytes (4 bpp)
- **Packet content size:** `414` bytes (`0x019E`)
- **Total packets:** `512` exact (`211,968 / 414 = 512`)
- **Transport:** Nordic UART Service (`6e400001-b5a3-f393-e0a9-e50e24dcca9e`), write `6e400002`, notify `6e400003` (`MTU = 487`)

## 6-Color Palette & Hardware Nibble Codes (`Zw` / `eS`)
Quantized by nearest Euclidean RGB distance: `(r - pr)^2 + (g - pg)^2 + (b - pb)^2`.

| Index | Color | RGB | Nibble (`eS[i]`) |
| --- | --- | --- | --- |
| `0` | Black | `(0, 0, 0)` | `0x0` |
| `1` | White | `(255, 255, 255)` | `0x1` |
| `2` | Yellow | `(255, 255, 0)` | `0x2` |
| `3` | Red | `(255, 0, 0)` | `0x3` |
| `4` | Green | `(0, 255, 0)` | `0x6` |
| `5` | Blue | `(0, 0, 255)` | `0x5` |

> Note: hardware code `0x4` is unused; **Green is `0x6`** and **Blue is `0x5`**.

### Calibrated E-Ink Pigment Palette (`--palette calibrated`)
Measured from a glare-free photo of the 6-column reference strip on `INKCARD_MAC_1` (bezel-normalized to `#F0F0F0`):

| Index | Color | Measured RGB | Hex | Nibble |
| --- | --- | --- | --- | --- |
| `0` | Black | `(46, 41, 49)` | `#2E2931` | `0x0` |
| `1` | White | `(190, 196, 198)` | `#BEC4C6` | `0x1` |
| `2` | Yellow | `(206, 193, 22)` | `#CEC116` | `0x2` |
| `3` | Red | `(144, 51, 31)` | `#90331F` | `0x3` |
| `4` | Green | `(74, 100, 82)` | `#4A6452` | `0x6` |
| `5` | Blue | `(22, 81, 166)` | `#1651A6` | `0x5` |

Use `--palette calibrated --dither` in [`scripts/upload_image.py`](../scripts/upload_image.py) for photos and gradients; keep `--palette srgb` for exact flat graphics.

### Pre-Dither Lift for Photos (Live-Verified Side-by-Side)
Comparing `sample_image/Human2.png` side by side on `INKCARD_MAC_1` vs. `INKCARD_MAC_2` against the LCD source:
- Without pre-dither lift, photos look noticeably **darker, flatter, and muddier** on E-Ink (shadows and dark blues crush toward grey-brown).
- Lifting **`brightness=1.30`, `contrast=1.08`, `saturation=1.18`** before `--palette calibrated --dither` produced much **brighter blues, punchier oranges, and cleaner skin tones**, closely matching the original LCD image.
- Default `--photo` preset in [`scripts/upload_image.py`](../scripts/upload_image.py) uses **`brightness=1.20`, `contrast=1.08`, `saturation=1.18`, `--palette calibrated`, `--dither`** (all overridable via `--brightness`, `--contrast`, `--saturation`).

### A/B Comparison vs. Official App (`cC` + Atkinson)
[`scripts/upload_image_app_algo.py`](../scripts/upload_image_app_algo.py) ports the official app's `cC` adaptive optimizer + Atkinson dithering (`75%` error diffusion) + `0.85`-damped serpentine Floyd-Steinberg. Side-by-side on `Human2.png`:
- **Our `calibrated` + Floyd-Steinberg (`--photo --brightness 1.05–1.20`):** Brighter, more vibrant colors indoors.
- **Official app (`cC` + Atkinson + `srgb`):** More muted indoors; keeps cleaner highlight separation and may read better in direct sunlight.

## Quick Usage (`scripts/upload_image.py`)
```bash
# Photo (auto center-crop, calibrated palette, dithering, brightness=1.20 / contrast=1.08 / saturation=1.18)
uv run --with bleak --with pillow python3 scripts/upload_image.py \
  --image sample_image/Human2.png --target INKCARD_MAC_1 --fit cover --photo

# Custom brightness / contrast / saturation + save quantized preview
uv run --with bleak --with pillow python3 scripts/upload_image.py \
  --image path/to/photo.png --target INKCARD_MAC_2 --photo \
  --brightness 1.30 --save-preview preview.png

# Crisp flat graphic or test card (default sRGB palette, no dithering)
uv run --with bleak --with pillow python3 scripts/upload_image.py \
  --test-card --target INKCARD_MAC_1
```

## Pixel Scan Order & Nibble Packing (`bitmapToBytesForBadgeSixColor552x768`)
- **Column-major scan:** `x = 0 .. 551` (left to right), inner loop `y = 0 .. 767` (top to bottom).
- **2 vertically adjacent pixels per byte:**
  - Even `y` → **high nibble** (`(code << 4) & 0xF0`)
  - Odd `y` → **low nibble** (`code & 0x0F`)
- Each column consumes `768 / 2 = 384` bytes → `552 × 384 = 211,968` bytes total.

## Packet Framing (`getProtocolPackets`)
- No `AC 00` header packet on `xiao` (`includeHeader = false`).
- No per-packet CRC/checksum.
- Each packet is `418` bytes (`4`-byte header + `414`-byte payload, fits inside `MTU = 487`):
  ```text
  [0xAC, 0x02, (seq >> 8) & 0xFF, seq & 0xFF, ...payload]
  ```
  where `seq = 0 .. 511` (`0x0000 .. 0x01FF`).

## BLE Upload Sequence (`sendXiaoImagePackets`)
1. **Select mode & slot / query capabilities:**
   - Send `AC 20 CA 04 00 <mode> <idx_hi> <idx_lo>` (`mode = 0` single display, `mode = 2` carousel).
   - Wait for `AC 20 CA ...` (20-byte response; bytes `[14..15]` = stored image count, `[16..17]` = max image count).
2. **Wait for transfer-ready:**
   - Poll `AC 2F CA` until notify `AC 2F CA 00` (ready; `01` = busy).
3. **Stream all 512 image packets (`AC 02 <hi> <lo> <414B>`):**
   - No per-packet protocol ACK is sent; on macOS CoreBluetooth, use GATT **`write-with-response`** (`response=True`, `delay=0 ms`), which reliably delivers all 512 packets in ~18 s. (`write-without-response` at 5 ms silently dropped packets on live hardware.)
4. **Wait for refresh completion:**
   - Expect notify **`91 02 00 19`** (`parseXiaoProjectionResult`: `status == 0` = success).

## Live Verification (`INKCARD_MAC_1`)
- Verified via [`scripts/upload_image.py --test-card`](../scripts/upload_image.py) (`mode=0, idx=0, response=True, delay=0.0ms`):
  - `512` packets (`418` B each) sent in `18.2s`
  - Received completion notify: **`91 02 00 19`** (`status=0`)
  - **Visually confirmed** on hardware: orientation (`TOP`, red `LEFT`, blue `RIGHT`) and all 6 color bars (`BLACK`, `WHITE`, `YELLOW`, `RED`, `GREEN`, `BLUE`) match accurately with no rotation or mirroring.
- **Auto-refresh & stored count:** Uploaded a solid black `552 × 768` image (`mode=0, idx=0`, `18.4s`, `91 02 00 19`). The device automatically flickered and refreshed the E-Ink screen on its own with no separate trigger command. Even in `mode=0, idx=0`, the `AC 20 CA` stored image count (`[14..15]`) incremented from `0/6` to `1/6` after the prior upload.
