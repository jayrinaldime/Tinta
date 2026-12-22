#!/usr/bin/env python3
"""Port of the official MemoInk app's 6-color E-Ink photo pipeline (app-service.js).

Separate from scripts/upload_image.py so both algorithms can be A/B compared:
  - cC(): Adaptive E-Ink photo optimizer (luminance/chroma histograms, shadow/midtone
          lift, contrast around p50, adaptive saturation boost, flat denoising, subtle
          unsharp-mask sharpening; leaves pure primary/BW pixels untouched).
  - aC(): Atkinson dithering (1/8 error diffused to 6 neighbors = 75% total).
  - floyd-steinberg: Serpentine Floyd-Steinberg with 0.85 error damping & weighted RGB.
"""

from __future__ import annotations

import argparse
import asyncio
import math
import os
import pathlib
import sys

from PIL import Image

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from scan_devices import PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402
from upload_image import (  # noqa: E402
    HARDWARE_CODES,
    HEIGHT,
    PACKET_CONTENT_BYTES,
    PALETTES,
    WIDTH,
    build_packets,
    fit_image,
    upload_to_device,
)

ATKINSON_OFFSETS = [(1, 0), (2, 0), (-1, 1), (0, 1), (1, 1), (0, 2)]


def _clamp_u8(v: float) -> int:
    if v <= 0:
        return 0
    if v >= 255:
        return 255
    return int(v + 0.5)


def _smoothstep(x: float) -> float:
    t = 0.0 if x < 0.0 else (1.0 if x > 1.0 else x)
    return t * t * (3.0 - 2.0 * t)


def _box_blur_luma(luma: list[float], w: int, h: int) -> list[float]:
    radius = max(2, min(12, round(min(w, h) / 100)))
    tmp = [0.0] * (w * h)
    for y in range(h):
        row = y * w
        acc = sum(luma[row + x] for x in range(min(w, radius + 1)))
        for x in range(w):
            lo = max(0, x - radius)
            hi = min(w - 1, x + radius)
            tmp[row + x] = acc / (hi - lo + 1)
            if x - radius >= 0:
                acc -= luma[row + x - radius]
            if x + radius + 1 < w:
                acc += luma[row + x + radius + 1]
    out = [0.0] * (w * h)
    for x in range(w):
        col = [tmp[y * w + x] for y in range(h)]
        acc = sum(col[y] for y in range(min(h, radius + 1)))
        for y in range(h):
            lo = max(0, y - radius)
            hi = min(h - 1, y + radius)
            out[y * w + x] = acc / (hi - lo + 1)
            if y - radius >= 0:
                acc -= col[y - radius]
            if y + radius + 1 < h:
                acc += col[y + radius + 1]
    return out


def optimize_eink_photo_6color(img: Image.Image) -> Image.Image:
    """Faithful port of cC(imageData, colorNum=6) from app-service.js."""
    rgb = img.convert("RGB")
    w, h = rgb.size
    n_px = w * h
    src = list(rgb.getdata())

    stride = max(1, n_px // 20000)
    l_hist = [0] * 256
    c_hist = [0] * 256
    hi_sat = mid_neutral = dark_px = samples = 0

    for i in range(0, n_px, stride):
        r, g, b = src[i]
        c = max(r, g, b) - min(r, g, b)
        y = round((77 * r + 150 * g + 29 * b) / 256)
        l_hist[y] += 1
        c_hist[c] += 1
        if c > 60:
            hi_sat += 1
        if 135 < y < 230 and c < 40:
            mid_neutral += 1
        if y < 85:
            dark_px += 1
        samples += 1

    def percentile(hist: list[int], q: float) -> int:
        target = samples * q
        acc = 0
        for idx, cnt in enumerate(hist):
            acc += cnt
            if acc >= target:
                return idx
        return 255

    v = 1.0 - _smoothstep((hi_sat / samples - 0.12) / 0.25)
    p10 = percentile(l_hist, 0.10)
    p50 = percentile(l_hist, 0.50)
    p90 = percentile(l_hist, 0.90)
    c75 = percentile(c_hist, 0.75)

    c_amt = _smoothstep((210.0 - p50) / 115.0)
    if v <= 0.0 and c_amt <= 0.0:
        return rgb

    scale_6 = 0.8
    k = c_amt * scale_6 * (0.07 + 0.18 * (1.0 - _smoothstep((p90 - p10 - 55.0) / 125.0)))
    x_lift = c_amt * scale_6 * min(28.0, max(0.0, 0.3 * (220.0 - p90)))
    t_mid = min(22.0, max(0.0, 0.8 * (225.0 - p90))) * _smoothstep(mid_neutral / samples / 0.35) * v
    i_dark = min(22.0, max(0.0, 0.4 * (75.0 - p10))) * _smoothstep(dark_px / samples / 0.30) * v
    n_blk = min(5.0, max(0.0, 0.4 * (30.0 - p10))) * v
    b_sat = min(0.60, max(0.0, (82.0 - c75) / 80.0)) * v

    luma = [(77 * r + 150 * g + 29 * b) / 256.0 for r, g, b in src]
    blurred = _box_blur_luma(luma, w, h)

    out_px = list(src)
    for idx in range(n_px):
        r, g, b = src[idx]
        # Skip pure primary / BW pixels so crisp text & graphics stay untouched
        if (r in (0, 255)) and (g in (0, 255)) and (b in (0, 255)):
            continue

        y_val = luma[idx]
        chroma = max(r, g, b) - min(r, g, b)
        col = idx % w
        u = y_val
        if 0 < col < w - 1 and w <= idx < n_px - w:
            l1, l2, l3, l4 = luma[idx - 1], luma[idx + 1], luma[idx - w], luma[idx + w]
            avg = (l1 + l2 + l3 + l4) / 4.0
            diff = y_val - avg
            if (max(l1, l2, l3, l4) - min(l1, l2, l3, l4)) < 12.0 and abs(diff) < 4.0:
                u += 0.3 * (avg - y_val)

        detail = y_val - blurred[idx]
        u += max(-5.0, min(8.0, 0.25 * detail)) * v

        neutral_w = 1.0 - _smoothstep((chroma - 12.0) / 48.0)
        f_mid = t_mid * _smoothstep((y_val - 110.0) / 65.0) * (1.0 - _smoothstep((y_val - 215.0) / 40.0)) * neutral_w
        y_dark = i_dark * _smoothstep((y_val - 12.0) / 38.0) * (1.0 - _smoothstep((y_val - 85.0) / 65.0))
        w_blk = n_blk * (1.0 - _smoothstep(y_val / 55.0))

        s_val = max(0.0, min(255.0, u + f_mid + y_dark - w_blk))
        if k > 0.0 or x_lift > 0.0:
            s_val = max(0.0, min(255.0, s_val + (s_val - p50) * k + x_lift * _smoothstep((s_val - 8.0) / 64.0)))

        sat_gain = (
            1.0
            + b_sat
            * (0.45 + 2.3 * (1.0 - _smoothstep((chroma / max(1, r, g, b) - 0.12) / 0.65)))
            * _smoothstep((chroma - 4.0) / 24.0)
            * _smoothstep((y_val - 12.0) / 38.0)
            * (1.0 - _smoothstep((y_val - 220.0) / 35.0))
        )
        hi_d = max(r, g, b) - y_val
        lo_d = min(r, g, b) - y_val
        if hi_d > 0:
            sat_gain = min(sat_gain, (255.0 - s_val) / hi_d)
        if lo_d < 0:
            sat_gain = min(sat_gain, s_val / -lo_d)

        out_px[idx] = (
            _clamp_u8(s_val + (r - y_val) * sat_gain),
            _clamp_u8(s_val + (g - y_val) * sat_gain),
            _clamp_u8(s_val + (b - y_val) * sat_gain),
        )

    out = Image.new("RGB", (w, h))
    out.putdata(out_px)
    return out


def _nearest_index(palette: list[tuple[int, int, int]], r: float, g: float, b: float, weighted: bool = False) -> int:
    best_i = 0
    best_d = float("inf")
    for i, (pr, pg, pb) in enumerate(palette):
        dr = r - pr
        dg = g - pg
        db = b - pb
        d = (0.3 * dr * dr + 0.59 * dg * dg + 0.11 * db * db) if weighted else (dr * dr + dg * dg + db * db)
        if d < best_d:
            best_d = d
            best_i = i
    return best_i


def quantize_app_algo(img: Image.Image, palette: list[tuple[int, int, int]], dither: str) -> tuple[list[int], Image.Image]:
    """Quantize using app-service.js Atkinson (aC), 0.85-damped serpentine FS, or nearest."""
    rgb = img.convert("RGB")
    w, h = rgb.size
    data = rgb.load()
    n_px = w * h

    buf_r = [0.0] * n_px
    buf_g = [0.0] * n_px
    buf_b = [0.0] * n_px
    for y in range(h):
        row = y * w
        for x in range(w):
            r, g, b = data[x, y]
            buf_r[row + x] = float(r)
            buf_g[row + x] = float(g)
            buf_b[row + x] = float(b)

    indices = [0] * n_px
    preview = Image.new("RGB", (w, h))
    pv = preview.load()

    if dither == "atkinson":
        for y in range(h):
            row = y * w
            for x in range(w):
                idx = row + x
                r, g, b = buf_r[idx], buf_g[idx], buf_b[idx]
                ci = _nearest_index(palette, _clamp_u8(r), _clamp_u8(g), _clamp_u8(b), weighted=False)
                pr, pg, pb = palette[ci]
                indices[idx] = ci
                pv[x, y] = (pr, pg, pb)
                er = (r - pr) / 8.0
                eg = (g - pg) / 8.0
                eb = (b - pb) / 8.0
                for dx, dy in ATKINSON_OFFSETS:
                    nx, ny = x + dx, y + dy
                    if 0 <= nx < w and ny < h:
                        nidx = ny * w + nx
                        buf_r[nidx] += er
                        buf_g[nidx] += eg
                        buf_b[nidx] += eb
    elif dither == "floyd-steinberg":
        damp = 0.85
        for y in range(h):
            direction = -1 if (y & 1) else 1
            xs = range(w) if direction == 1 else range(w - 1, -1, -1)
            row = y * w
            for x in xs:
                idx = row + x
                r = _clamp_u8(buf_r[idx])
                g = _clamp_u8(buf_g[idx])
                b = _clamp_u8(buf_b[idx])
                ci = _nearest_index(palette, r, g, b, weighted=True)
                pr, pg, pb = palette[ci]
                indices[idx] = ci
                pv[x, y] = (pr, pg, pb)
                er = int((r - pr) * damp)
                eg = int((g - pg) * damp)
                eb = int((b - pb) * damp)
                for dx, dy, wt in ((direction, 0, 7 / 16), (-direction, 1, 3 / 16), (0, 1, 5 / 16), (direction, 1, 1 / 16)):
                    nx, ny = x + dx, y + dy
                    if 0 <= nx < w and ny < h:
                        nidx = ny * w + nx
                        buf_r[nidx] = _clamp_u8(buf_r[nidx] + er * wt)
                        buf_g[nidx] = _clamp_u8(buf_g[nidx] + eg * wt)
                        buf_b[nidx] = _clamp_u8(buf_b[nidx] + eb * wt)
    else:
        for y in range(h):
            row = y * w
            for x in range(w):
                idx = row + x
                ci = _nearest_index(palette, buf_r[idx], buf_g[idx], buf_b[idx], weighted=False)
                indices[idx] = ci
                pv[x, y] = palette[ci]

    return indices, preview


def pack_indices_552x768(indices: list[int]) -> bytes:
    out = bytearray(math.ceil(WIDTH * HEIGHT / 2))
    pos = 0
    for x in range(WIDTH):
        for y in range(0, HEIGHT, 2):
            hi = HARDWARE_CODES[indices[y * WIDTH + x]] & 0x0F
            lo = HARDWARE_CODES[indices[(y + 1) * WIDTH + x]] & 0x0F
            out[pos] = (hi << 4) | lo
            pos += 1
    return bytes(out)


def main() -> int:
    parser = argparse.ArgumentParser(description="Upload image using MemoInk app's cC optimizer + Atkinson/damped-FS dithering.")
    parser.add_argument("--image", required=True, type=pathlib.Path, help="Path to source image")
    parser.add_argument("--target", default="INKCARD_MAC_1", help="Env var in .env (default: INKCARD_MAC_1)")
    parser.add_argument("--fit", choices=["cover", "contain", "stretch"], default="cover")
    parser.add_argument("--dither", choices=["atkinson", "floyd-steinberg", "none"], default="atkinson")
    parser.add_argument("--palette", choices=["srgb", "calibrated"], default="srgb")
    parser.add_argument("--no-optimize", action="store_true", help="Disable cC adaptive E-Ink photo optimizer")
    parser.add_argument("--mode", type=int, default=0, choices=[0, 2])
    parser.add_argument("--index", type=int, default=0)
    parser.add_argument("--timeout", type=float, default=25.0)
    parser.add_argument("--save-preview", type=pathlib.Path, help="Optional path to save preview PNG")
    parser.add_argument("--dry-run", action="store_true", help="Process only; do not connect or upload")
    args = parser.parse_args()

    img = fit_image(Image.open(args.image), WIDTH, HEIGHT, args.fit)
    if not args.no_optimize:
        print("Applying cC adaptive E-Ink photo optimizer...")
        img = optimize_eink_photo_6color(img)

    print(f"Quantizing with dither={args.dither}, palette={args.palette}...")
    indices, preview = quantize_app_algo(img, PALETTES[args.palette], args.dither)
    if args.save_preview:
        preview.save(args.save_preview)
        print(f"Saved preview to {args.save_preview}")

    raw = pack_indices_552x768(indices)
    packets = build_packets(raw, PACKET_CONTENT_BYTES)
    print(f"Encoded {WIDTH}x{HEIGHT} -> {len(raw)}B raw -> {len(packets)} packets ({len(packets[0])}B each)")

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
            delay_ms=0.0,
            write_with_response=True,
            scan_timeout=args.timeout,
            confirm_timeout=45.0,
        )
    )
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
