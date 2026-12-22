#!/usr/bin/env python3
"""Encode and upload images (or a 6-color test card) to an Inkcard-A0-6 display.

Implements the exact 552x768 6-color column-major 4 bpp format from app-service.js:
  - Palette Zw: Black, White, Yellow, Red, Green, Blue
  - Nibble map eS: [0, 1, 2, 3, 6, 5]
  - Scan: x = 0..551 (left->right), y = 0..767 (top->bottom)
  - Packing: even y -> high nibble, odd y -> low nibble (211,968 bytes total)
  - Packets: 512 x [AC 02 <seq_hi> <seq_lo> <414 payload bytes>]
"""

from __future__ import annotations

import argparse
import asyncio
import math
import os
import pathlib
import sys
import time
from typing import Any

from bleak import BleakClient
from PIL import Image, ImageDraw, ImageEnhance, ImageFont

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from inspect_gatt import find_target_devices  # noqa: E402
from query_capabilities import NUS_RX_WRITE, NUS_TX_NOTIFY, parse_capability_response  # noqa: E402
from scan_devices import PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402

WIDTH = 552
HEIGHT = 768
PACKET_CONTENT_BYTES = 414

# Zw palette and eS hardware nibble codes from app-service.js
PALETTE_RGB: list[tuple[int, int, int]] = [
    (0, 0, 0),       # 0: Black  -> 0
    (255, 255, 255), # 1: White  -> 1
    (255, 255, 0),   # 2: Yellow -> 2
    (255, 0, 0),     # 3: Red    -> 3
    (0, 255, 0),     # 4: Green  -> 6
    (0, 0, 255),     # 5: Blue   -> 5
]
# Measured from INKCARD_MAC_1 6-column reference photo, bezel-normalized to (240,240,240)
CALIBRATED_PALETTE_RGB: list[tuple[int, int, int]] = [
    (46, 41, 49),    # 0: Black  #2E2931 -> 0
    (190, 196, 198), # 1: White  #BEC4C6 -> 1
    (206, 193, 22),  # 2: Yellow #CEC116 -> 2
    (144, 51, 31),   # 3: Red    #90331F -> 3
    (74, 100, 82),   # 4: Green  #4A6452 -> 6
    (22, 81, 166),   # 5: Blue   #1651A6 -> 5
]
PALETTES: dict[str, list[tuple[int, int, int]]] = {
    "srgb": PALETTE_RGB,
    "calibrated": CALIBRATED_PALETTE_RGB,
}
HARDWARE_CODES: list[int] = [0, 1, 2, 3, 6, 5]


def nearest_palette_index(r: int, g: int, b: int) -> int:
    best_i = 0
    best_d = 1 << 30
    for i, (pr, pg, pb) in enumerate(PALETTE_RGB):
        dr = r - pr
        dg = g - pg
        db = b - pb
        d = dr * dr + dg * dg + db * db
        if d < best_d:
            best_d = d
            best_i = i
    return best_i


def build_test_card(width: int = WIDTH, height: int = HEIGHT, label: str = "INKCARD-A0-6") -> Image.Image:
    """Create a crisp 6-color orientation & color verification card."""
    img = Image.new("RGB", (width, height), (255, 255, 255))
    draw = ImageDraw.Draw(img)

    # Top/bottom orientation markers & border
    draw.rectangle([0, 0, width - 1, height - 1], outline=(0, 0, 0), width=6)
    draw.rectangle([12, 12, width - 13, 92], fill=(0, 0, 0))

    try:
        font_lg = ImageFont.truetype("/System/Library/Fonts/Helvetica.ttc", 36)
        font_md = ImageFont.truetype("/System/Library/Fonts/Helvetica.ttc", 26)
    except OSError:
        font_lg = ImageFont.load_default()
        font_md = ImageFont.load_default()

    draw.text((28, 30), f"TOP  •  {label}", fill=(255, 255, 255), font=font_lg)

    # 6 labeled horizontal color bars
    bars = [
        ("BLACK (0x0)", (0, 0, 0), (255, 255, 255)),
        ("WHITE (0x1)", (255, 255, 255), (0, 0, 0)),
        ("YELLOW (0x2)", (255, 255, 0), (0, 0, 0)),
        ("RED (0x3)", (255, 0, 0), (255, 255, 255)),
        ("GREEN (0x6)", (0, 255, 0), (0, 0, 0)),
        ("BLUE (0x5)", (0, 0, 255), (255, 255, 255)),
    ]
    top_y = 112
    bar_h = 84
    gap = 12
    for i, (name, bg, fg) in enumerate(bars):
        y0 = top_y + i * (bar_h + gap)
        y1 = y0 + bar_h
        draw.rectangle([24, y0, width - 25, y1], fill=bg, outline=(0, 0, 0), width=3)
        draw.text((48, y0 + 26), name, fill=fg, font=font_lg)

    # Left / Right orientation markers in footer
    foot_y0 = top_y + len(bars) * (bar_h + gap) + 8
    draw.rectangle([24, foot_y0, 190, height - 24], fill=(255, 0, 0))
    draw.text((54, foot_y0 + 22), "LEFT", fill=(255, 255, 255), font=font_md)
    draw.rectangle([width - 191, foot_y0, width - 25, height - 24], fill=(0, 0, 255))
    draw.text((width - 160, foot_y0 + 22), "RIGHT", fill=(255, 255, 255), font=font_md)
    draw.text((216, foot_y0 + 22), "552x768", fill=(0, 0, 0), font=font_md)
    return img


def fit_image(img: Image.Image, width: int, height: int, mode: str) -> Image.Image:
    rgb = img.convert("RGB")
    if rgb.size == (width, height):
        return rgb
    if mode == "stretch":
        return rgb.resize((width, height), Image.Resampling.LANCZOS)
    if mode == "contain":
        scale = min(width / rgb.width, height / rgb.height)
        nw, nh = max(1, round(rgb.width * scale)), max(1, round(rgb.height * scale))
        resized = rgb.resize((nw, nh), Image.Resampling.LANCZOS)
        canvas = Image.new("RGB", (width, height), (255, 255, 255))
        canvas.paste(resized, ((width - nw) // 2, (height - nh) // 2))
        return canvas
    # Default: cover (aspect-preserving center crop)
    scale = max(width / rgb.width, height / rgb.height)
    nw, nh = max(width, round(rgb.width * scale)), max(height, round(rgb.height * scale))
    resized = rgb.resize((nw, nh), Image.Resampling.LANCZOS)
    left = (nw - width) // 2
    top = (nh - height) // 2
    return resized.crop((left, top, left + width, top + height))


def quantize_image(img: Image.Image, dither: bool, palette_name: str = "srgb") -> Image.Image:
    palette = PALETTES[palette_name]
    pal_img = Image.new("P", (1, 1))
    flat_pal: list[int] = []
    for r, g, b in palette:
        flat_pal.extend([r, g, b])
    flat_pal.extend(list(palette[0]) * (256 - len(palette)))
    pal_img.putpalette(flat_pal)
    dither_mode = Image.Dither.FLOYDSTEINBERG if dither else Image.Dither.NONE
    return img.convert("RGB").quantize(palette=pal_img, dither=dither_mode)


def encode_552x768(img: Image.Image, dither: bool = False, palette_name: str = "srgb") -> bytes:
    """Pack a 552x768 image into 211,968 bytes (column-major, 4 bpp, even y = high nibble)."""
    if img.size != (WIDTH, HEIGHT):
        raise ValueError(f"Expected {WIDTH}x{HEIGHT}, got {img.size[0]}x{img.size[1]}")
    indexed = quantize_image(img, dither=dither, palette_name=palette_name)
    px = indexed.load()
    out = bytearray(math.ceil(WIDTH * HEIGHT / 2))
    pos = 0
    for x in range(WIDTH):
        for y in range(0, HEIGHT, 2):
            c_hi = px[x, y]
            c_lo = px[x, y + 1]
            hi = HARDWARE_CODES[c_hi if c_hi < len(HARDWARE_CODES) else 0] & 0x0F
            lo = HARDWARE_CODES[c_lo if c_lo < len(HARDWARE_CODES) else 0] & 0x0F
            out[pos] = (hi << 4) | lo
            pos += 1
    return bytes(out)


def build_packets(raw_bytes: bytes, content_bytes: int = PACKET_CONTENT_BYTES) -> list[bytes]:
    packets: list[bytes] = []
    total = math.ceil(len(raw_bytes) / content_bytes)
    for seq in range(total):
        chunk = raw_bytes[seq * content_bytes : (seq + 1) * content_bytes]
        header = bytes([0xAC, 0x02, (seq >> 8) & 0xFF, seq & 0xFF])
        packets.append(header + chunk)
    return packets


async def upload_to_device(
    label: str,
    mac: str,
    packets: list[bytes],
    mode: int,
    image_index: int,
    delay_ms: float,
    write_with_response: bool,
    scan_timeout: float,
    confirm_timeout: float,
) -> bool:
    print(f"Scanning up to {scan_timeout:.0f}s for {label}...")
    found = await find_target_devices({mac: label}, scan_timeout)
    dev = found.get(mac)
    if dev is None:
        print(f"Could not find {label}.")
        return False

    queue: asyncio.Queue[bytes] = asyncio.Queue()
    projection_result: dict[str, Any] = {}
    done_event = asyncio.Event()

    def on_notify(_sender: Any, data: bytearray) -> None:
        raw = bytes(data)
        queue.put_nowait(raw)
        if raw[:2] == bytes([0x91, 0x02]) and len(raw) >= 3:
            projection_result["raw"] = raw.hex(" ").upper()
            projection_result["status"] = raw[2]
            done_event.set()
        else:
            print(f"  <- notify ({len(raw)}B): {raw.hex(' ').upper()}")

    async with BleakClient(dev, timeout=20.0) as client:
        print(f"Connected to {dev.name or 'inkcard'} [{label}] (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, on_notify)
        try:
            await asyncio.sleep(0.2)

            # 1. Select mode & slot via AC 20 CA
            cap_cmd = bytes([0xAC, 0x20, 0xCA, 0x04, 0x00, mode & 0xFF, (image_index >> 8) & 0xFF, image_index & 0xFF])
            print(f"  -> AC 20 CA (mode={mode}, idx={image_index}): {cap_cmd.hex(' ').upper()}")
            await client.write_gatt_char(NUS_RX_WRITE, cap_cmd, response=True)
            cap_raw = await asyncio.wait_for(queue.get(), timeout=5.0)
            cap = parse_capability_response(cap_raw)
            if cap is None:
                print(f"Unexpected AC 20 CA response: {cap_raw.hex(' ').upper()}")
                return False
            if len(cap_raw) >= 18:
                stored = (cap_raw[14] << 8) | cap_raw[15]
                max_imgs = (cap_raw[16] << 8) | cap_raw[17]
                print(f"  Capability OK: {cap['width']}x{cap['height']}, batt={cap['battery']}%, stored={stored}/{max_imgs}, busy={cap['is_busy']}")

            # 2. Poll AC 2F CA until ready
            deadline = time.monotonic() + 15.0
            ready = False
            while time.monotonic() < deadline:
                while not queue.empty():
                    queue.get_nowait()
                await client.write_gatt_char(NUS_RX_WRITE, bytes([0xAC, 0x2F, 0xCA]), response=True)
                try:
                    resp = await asyncio.wait_for(queue.get(), timeout=3.0)
                    if resp[:3] == bytes([0xAC, 0x2F, 0xCA]) and len(resp) >= 4:
                        if resp[3] == 0:
                            ready = True
                            break
                        print("  Device busy, retrying AC 2F CA...")
                except asyncio.TimeoutError:
                    pass
                await asyncio.sleep(0.5)
            if not ready:
                print("Timed out waiting for AC 2F CA 00 (transfer ready).")
                return False

            # 3. Stream packets
            total = len(packets)
            t0 = time.monotonic()
            print(f"  Sending {total} packets ({len(packets[0])}B each, response={write_with_response}, delay={delay_ms}ms)...")
            for i, pkt in enumerate(packets):
                await client.write_gatt_char(NUS_RX_WRITE, pkt, response=write_with_response)
                if (i + 1) % 64 == 0 or i + 1 == total:
                    elapsed = time.monotonic() - t0
                    print(f"    {i + 1}/{total} ({(i + 1) * 100 // total}%) — {elapsed:.1f}s")
                if delay_ms > 0 and i + 1 < total:
                    await asyncio.sleep(delay_ms / 1000.0)

            # 4. Wait for 91 02 00 refresh confirmation
            print(f"  Waiting up to {confirm_timeout:.0f}s for 91 02 00 completion notify...")
            try:
                await asyncio.wait_for(done_event.wait(), timeout=confirm_timeout)
            except asyncio.TimeoutError:
                print("  Timed out waiting for 91 02 completion notify. Check the screen!")
                return False

            status = projection_result.get("status")
            print(f"  <- completion notify: {projection_result.get('raw')} (status={status})")
            return status == 0
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)


def main() -> int:
    parser = argparse.ArgumentParser(description="Encode and upload an image to Inkcard-A0-6.")
    src = parser.add_mutually_exclusive_group(required=True)
    src.add_argument("--image", type=pathlib.Path, help="Path to source image file")
    src.add_argument("--test-card", action="store_true", help="Generate a 6-color orientation test card")
    parser.add_argument("--target", default="INKCARD_MAC_1", help="Env var name in .env (default: INKCARD_MAC_1)")
    parser.add_argument("--mode", type=int, default=0, choices=[0, 2], help="0=single (default), 2=carousel")
    parser.add_argument("--index", type=int, default=0, help="imageIndex (0..5, default: 0)")
    parser.add_argument("--fit", choices=["cover", "contain", "stretch"], default="cover", help="Resize mode (default: cover)")
    parser.add_argument("--dither", action="store_true", help="Enable Floyd-Steinberg dithering")
    parser.add_argument("--palette", choices=["srgb", "calibrated"], default="srgb", help="Quantization palette: srgb (default) or calibrated (measured E-Ink pigments)")
    parser.add_argument("--brightness", type=float, default=1.0, help="Pre-dither brightness factor (default: 1.0)")
    parser.add_argument("--contrast", type=float, default=1.0, help="Pre-dither contrast factor (default: 1.0)")
    parser.add_argument("--saturation", type=float, default=1.0, help="Pre-dither color saturation factor (default: 1.0)")
    parser.add_argument("--photo", action="store_true", help="Preset for photos: calibrated palette + dither + brightness=1.20, contrast=1.08, saturation=1.18")
    parser.add_argument("--delay-ms", type=float, default=0.0, help="Inter-packet delay in ms (default: 0)")
    parser.add_argument("--no-response", action="store_true", help="Use write-without-response (faster, may drop packets on macOS)")
    parser.add_argument("--timeout", type=float, default=20.0, help="Scan timeout in seconds (default: 20)")
    parser.add_argument("--confirm-timeout", type=float, default=45.0, help="Refresh confirm timeout in seconds (default: 45)")
    parser.add_argument("--save-preview", type=pathlib.Path, help="Optional path to save the quantized preview PNG")
    parser.add_argument("--dry-run", action="store_true", help="Encode only; do not connect or upload")
    args = parser.parse_args()

    if args.test_card:
        img = build_test_card(label=args.target)
    else:
        img = fit_image(Image.open(args.image), WIDTH, HEIGHT, args.fit)

    if args.photo:
        args.palette = "calibrated"
        args.dither = True
        if args.brightness == 1.0:
            args.brightness = 1.20
        if args.contrast == 1.0:
            args.contrast = 1.08
        if args.saturation == 1.0:
            args.saturation = 1.18

    if args.brightness != 1.0:
        img = ImageEnhance.Brightness(img).enhance(args.brightness)
    if args.contrast != 1.0:
        img = ImageEnhance.Contrast(img).enhance(args.contrast)
    if args.saturation != 1.0:
        img = ImageEnhance.Color(img).enhance(args.saturation)

    if args.save_preview:
        quantize_image(img, dither=args.dither, palette_name=args.palette).convert("RGB").save(args.save_preview)
        print(f"Saved quantized preview to {args.save_preview}")

    raw_bytes = encode_552x768(img, dither=args.dither, palette_name=args.palette)
    packets = build_packets(raw_bytes, PACKET_CONTENT_BYTES)
    print(f"Encoded {WIDTH}x{HEIGHT} -> {len(raw_bytes)}B raw -> {len(packets)} packets ({len(packets[0])}B each)")

    if args.dry_run:
        return 0

    load_dotenv(PROJECT_ROOT / ".env")
    mac_raw = os.environ.get(args.target)
    if not mac_raw:
        print(f"{args.target} not found in .env")
        return 1
    mac = normalize_mac(mac_raw)
    if not mac:
        print(f"Invalid MAC for {args.target}")
        return 1

    ok = asyncio.run(
        upload_to_device(
            label=args.target,
            mac=mac,
            packets=packets,
            mode=args.mode,
            image_index=args.index,
            delay_ms=args.delay_ms,
            write_with_response=not args.no_response,
            scan_timeout=args.timeout,
            confirm_timeout=args.confirm_timeout,
        )
    )
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
