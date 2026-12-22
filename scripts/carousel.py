#!/usr/bin/env python3
"""Carousel / slideshow CLI for Inkcard-A0-6 displays over Nordic UART (NUS).

Subcommands:
  clear        Clear all stored images via AC 21 CA (stops carousel; keeps current screen)
  set-interval Set slideshow dwell interval (seconds) via AC 22 CA
  upload       Clear stored images, upload 1..6 images in carouselMode=2, and set interval
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
import sys
import time
from typing import Any

from bleak import BleakClient
from PIL import Image, ImageEnhance

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from inspect_gatt import find_target_devices  # noqa: E402
from query_capabilities import NUS_RX_WRITE, NUS_TX_NOTIFY  # noqa: E402
from scan_devices import PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402
from upload_image import (  # noqa: E402
    HEIGHT,
    PACKET_CONTENT_BYTES,
    WIDTH,
    build_packets,
    encode_552x768,
    fit_image,
)


def resolve_mac(target: str) -> str:
    load_dotenv(PROJECT_ROOT / ".env")
    raw = os.environ.get(target)
    if not raw:
        raise SystemExit(f"{target} not found in .env")
    mac = normalize_mac(raw)
    if not mac:
        raise SystemExit(f"Invalid MAC for {target}")
    return mac


async def wait_for_prefix(queue: asyncio.Queue[bytes], prefix: bytes, timeout: float = 6.0) -> bytes:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        rem = max(0.1, deadline - time.monotonic())
        resp = await asyncio.wait_for(queue.get(), timeout=rem)
        if resp.startswith(prefix):
            return resp
    raise asyncio.TimeoutError(f"Timed out waiting for {prefix.hex(' ').upper()}")


def drain(queue: asyncio.Queue[bytes]) -> None:
    while not queue.empty():
        queue.get_nowait()


async def query_cap_line(client: BleakClient, queue: asyncio.Queue[bytes]) -> None:
    drain(queue)
    await client.write_gatt_char(
        NUS_RX_WRITE, bytes([0xAC, 0x20, 0xCA, 0x04, 0x00, 0x00, 0x00, 0x00]), response=True
    )
    resp = await wait_for_prefix(queue, bytes([0xAC, 0x20, 0xCA]), 5.0)
    if len(resp) >= 18:
        stored = (resp[14] << 8) | resp[15]
        max_imgs = (resp[16] << 8) | resp[17]
        batt = resp[12] & 0x7F
        print(f"  AC 20 CA -> batt={batt}%, stored={stored}/{max_imgs}, raw={resp.hex(' ').upper()}")
    else:
        print(f"  AC 20 CA -> {resp.hex(' ').upper()}")


async def cmd_clear(args: argparse.Namespace) -> int:
    mac = resolve_mac(args.target)
    found = await find_target_devices({mac: args.target}, args.timeout)
    dev = found.get(mac)
    if not dev:
        print(f"Could not find {args.target}.")
        return 1

    queue: asyncio.Queue[bytes] = asyncio.Queue()

    async with BleakClient(dev, timeout=20.0) as client:
        print(f"Connected to {dev.name or 'inkcard'} [{args.target}] (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, lambda _s, d: queue.put_nowait(bytes(d)))
        try:
            await asyncio.sleep(0.2)
            drain(queue)
            await client.write_gatt_char(NUS_RX_WRITE, bytes([0xAC, 0x21, 0xCA]), response=True)
            resp = await wait_for_prefix(queue, bytes([0xAC, 0x21, 0xCA]), 6.0)
            print(f"  AC 21 CA -> {resp.hex(' ').upper()}")
            ok = resp.endswith(b"\x00")
            await query_cap_line(client, queue)
            return 0 if ok else 1
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)


async def cmd_set_interval(args: argparse.Namespace) -> int:
    sec = max(1, min(65535, args.seconds))
    mac = resolve_mac(args.target)
    found = await find_target_devices({mac: args.target}, args.timeout)
    dev = found.get(mac)
    if not dev:
        print(f"Could not find {args.target}.")
        return 1

    queue: asyncio.Queue[bytes] = asyncio.Queue()
    cmd = bytes([0xAC, 0x22, 0xCA, 0x02, (sec >> 8) & 0xFF, sec & 0xFF])

    async with BleakClient(dev, timeout=20.0) as client:
        print(f"Connected to {dev.name or 'inkcard'} [{args.target}] (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, lambda _s, d: queue.put_nowait(bytes(d)))
        try:
            await asyncio.sleep(0.2)
            drain(queue)
            await client.write_gatt_char(NUS_RX_WRITE, cmd, response=True)
            resp = await wait_for_prefix(queue, bytes([0xAC, 0x22, 0xCA]), 6.0)
            print(f"  AC 22 CA ({sec}s: {cmd.hex(' ').upper()}) -> {resp.hex(' ').upper()}")
            return 0 if resp.endswith(b"\x00") else 1
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)


def prepare_image_packets(path: pathlib.Path, args: argparse.Namespace) -> list[bytes]:
    img = fit_image(Image.open(path), WIDTH, HEIGHT, args.fit)
    palette = args.palette
    dither = args.dither
    brightness = args.brightness
    contrast = args.contrast
    saturation = args.saturation

    if args.photo:
        palette = "calibrated"
        dither = True
        if brightness == 1.0:
            brightness = 1.20
        if contrast == 1.0:
            contrast = 1.08
        if saturation == 1.0:
            saturation = 1.18

    if brightness != 1.0:
        img = ImageEnhance.Brightness(img).enhance(brightness)
    if contrast != 1.0:
        img = ImageEnhance.Contrast(img).enhance(contrast)
    if saturation != 1.0:
        img = ImageEnhance.Color(img).enhance(saturation)

    raw = encode_552x768(img, dither=dither, palette_name=palette)
    return build_packets(raw, PACKET_CONTENT_BYTES)


async def cmd_upload(args: argparse.Namespace) -> int:
    if not (1 <= len(args.images) <= 6):
        print("Carousel supports 1 to 6 images.")
        return 1

    encoded: list[tuple[pathlib.Path, list[bytes]]] = []
    for img_path in args.images:
        pkts = prepare_image_packets(img_path, args)
        encoded.append((img_path, pkts))
        print(f"Prepared {img_path.name}: {len(pkts)} packets ({len(pkts[0])}B each)")

    if args.dry_run:
        return 0

    mac = resolve_mac(args.target)
    found = await find_target_devices({mac: args.target}, args.timeout)
    dev = found.get(mac)
    if not dev:
        print(f"Could not find {args.target}.")
        return 1

    queue: asyncio.Queue[bytes] = asyncio.Queue()
    proj_event = asyncio.Event()
    proj_result: dict[str, Any] = {}

    def on_notify(_sender: Any, data: bytearray) -> None:
        raw = bytes(data)
        queue.put_nowait(raw)
        if raw[:2] == bytes([0x91, 0x02]) and len(raw) >= 3:
            proj_result["raw"] = raw.hex(" ").upper()
            proj_result["status"] = raw[2]
            proj_event.set()

    async with BleakClient(dev, timeout=20.0) as client:
        print(f"Connected to {dev.name or 'inkcard'} [{args.target}] (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, on_notify)
        try:
            await asyncio.sleep(0.2)

            if not args.no_clear:
                drain(queue)
                await client.write_gatt_char(NUS_RX_WRITE, bytes([0xAC, 0x21, 0xCA]), response=True)
                clr = await wait_for_prefix(queue, bytes([0xAC, 0x21, 0xCA]), 6.0)
                print(f"  Clear AC 21 CA -> {clr.hex(' ').upper()}")
                if not clr.endswith(b"\x00"):
                    return 1

            for idx, (img_path, pkts) in enumerate(encoded):
                t0 = time.monotonic()
                drain(queue)
                cap_cmd = bytes([0xAC, 0x20, 0xCA, 0x04, 0x00, 0x02, (idx >> 8) & 0xFF, idx & 0xFF])
                await client.write_gatt_char(NUS_RX_WRITE, cap_cmd, response=True)
                cap_raw = await wait_for_prefix(queue, bytes([0xAC, 0x20, 0xCA]), 5.0)
                stored = (cap_raw[14] << 8) | cap_raw[15] if len(cap_raw) >= 16 else -1
                max_imgs = (cap_raw[16] << 8) | cap_raw[17] if len(cap_raw) >= 18 else -1
                print(f"  [{idx + 1}/{len(encoded)}] {img_path.name} (stored={stored}/{max_imgs})...")

                ready = False
                deadline = time.monotonic() + 20.0
                while time.monotonic() < deadline:
                    drain(queue)
                    await client.write_gatt_char(NUS_RX_WRITE, bytes([0xAC, 0x2F, 0xCA]), response=True)
                    try:
                        r = await wait_for_prefix(queue, bytes([0xAC, 0x2F, 0xCA]), 3.0)
                        if len(r) >= 4 and r[3] == 0:
                            ready = True
                            break
                    except asyncio.TimeoutError:
                        pass
                    await asyncio.sleep(0.5)
                if not ready:
                    print("  Timed out waiting for AC 2F CA 00.")
                    return 1

                proj_event.clear()
                proj_result.clear()
                for pkt in pkts:
                    await client.write_gatt_char(NUS_RX_WRITE, pkt, response=True)

                await asyncio.wait_for(proj_event.wait(), timeout=45.0)
                elapsed = time.monotonic() - t0
                print(f"    <- {proj_result.get('raw')} (status={proj_result.get('status')}) in {elapsed:.1f}s")
                if proj_result.get("status") != 0:
                    return 1

            sec = max(1, min(65535, args.interval))
            cmd = bytes([0xAC, 0x22, 0xCA, 0x02, (sec >> 8) & 0xFF, sec & 0xFF])
            drain(queue)
            await client.write_gatt_char(NUS_RX_WRITE, cmd, response=True)
            ir = await wait_for_prefix(queue, bytes([0xAC, 0x22, 0xCA]), 6.0)
            print(f"  Interval AC 22 CA ({sec}s) -> {ir.hex(' ').upper()}")
            if not ir.endswith(b"\x00"):
                return 1

            await query_cap_line(client, queue)
            return 0
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)


def main() -> int:
    parser = argparse.ArgumentParser(description="Manage Inkcard-A0-6 carousel playback.")
    parser.add_argument("--target", default="INKCARD_MAC_1", help="Env var in .env (default: INKCARD_MAC_1)")
    parser.add_argument("--timeout", type=float, default=25.0, help="Scan timeout in seconds (default: 25)")

    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("clear", help="Clear all stored images (AC 21 CA) and stop carousel")

    p_int = sub.add_parser("set-interval", help="Set carousel dwell interval in seconds (AC 22 CA)")
    p_int.add_argument("seconds", type=int, help="Dwell time after each ~20s refresh (firmware accepted 30s; rejected 10s)")

    p_up = sub.add_parser("upload", help="Clear, upload 1..6 images in carousel mode, and set interval")
    p_up.add_argument("images", nargs="+", type=pathlib.Path, help="1 to 6 image paths in display order")
    p_up.add_argument("--interval", type=int, default=180, help="Dwell interval in seconds (default: 180)")
    p_up.add_argument("--no-clear", action="store_true", help="Skip initial AC 21 CA bulk clear")
    p_up.add_argument("--fit", choices=["cover", "contain", "stretch"], default="cover")
    p_up.add_argument("--dither", action="store_true")
    p_up.add_argument("--palette", choices=["srgb", "calibrated"], default="srgb")
    p_up.add_argument("--brightness", type=float, default=1.0)
    p_up.add_argument("--contrast", type=float, default=1.0)
    p_up.add_argument("--saturation", type=float, default=1.0)
    p_up.add_argument("--photo", action="store_true", help="Calibrated + dither + brightness=1.20/contrast=1.08/saturation=1.18")
    p_up.add_argument("--dry-run", action="store_true", help="Encode images without connecting")

    args = parser.parse_args()
    if args.command == "clear":
        return asyncio.run(cmd_clear(args))
    if args.command == "set-interval":
        return asyncio.run(cmd_set_interval(args))
    if args.command == "upload":
        return asyncio.run(cmd_upload(args))
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
