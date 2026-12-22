#!/usr/bin/env python3
"""Clear all stored carousel images and wipe the active screen on Inkcard-A0-6.

Steps per device:
  1. Send AC 21 CA to delete all stored images (and stop any running carousel).
  2. Query capability/select mode=0, idx=0 via AC 20 CA.
  3. Upload a solid white (default) or black 552x768 image so the visible
     display is also cleared.

Usage:
  uv run --with bleak python scripts/clear_screen.py --target INKCARD_MAC_1
  uv run --with bleak python scripts/clear_screen.py --target all
  uv run --with bleak python scripts/clear_screen.py --target INKCARD_MAC_2 --color black
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
import sys
import time

from bleak import BleakClient

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from inspect_gatt import find_target_devices  # noqa: E402
from query_capabilities import NUS_RX_WRITE, NUS_TX_NOTIFY  # noqa: E402
from scan_devices import PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402

WIDTH = 552
HEIGHT = 768
PACKET_CONTENT_BYTES = 414
RAW_BYTES = (WIDTH * HEIGHT) // 2  # 211,968 bytes = 512 * 414

# Hardware 4-bit color nibbles (packed high=even y, low=odd y)
COLOR_NIBBLES = {
    "black": 0x0,
    "white": 0x1,
}


def resolve_targets(target: str) -> dict[str, str]:
    load_dotenv(PROJECT_ROOT / ".env")
    names = ["INKCARD_MAC_1", "INKCARD_MAC_2"] if target == "all" else [target]
    mapping: dict[str, str] = {}
    for name in names:
        raw = os.environ.get(name)
        if not raw:
            raise SystemExit(f"{name} not found in .env")
        mac = normalize_mac(raw)
        if not mac:
            raise SystemExit(f"Invalid MAC for {name}")
        mapping[mac] = name
    return mapping


def build_solid_packets(color: str) -> list[bytes]:
    nibble = COLOR_NIBBLES[color]
    packed_byte = (nibble << 4) | nibble
    payload = bytes([packed_byte]) * RAW_BYTES
    packets: list[bytes] = []
    for idx, offset in enumerate(range(0, RAW_BYTES, PACKET_CONTENT_BYTES)):
        chunk = payload[offset : offset + PACKET_CONTENT_BYTES]
        header = bytes([0xAC, 0x02, (idx >> 8) & 0xFF, idx & 0xFF])
        packets.append(header + chunk)
    return packets


def drain(queue: asyncio.Queue[bytes]) -> None:
    while not queue.empty():
        queue.get_nowait()


async def wait_for_prefix(queue: asyncio.Queue[bytes], prefix: bytes, timeout: float = 6.0) -> bytes:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        rem = max(0.1, deadline - time.monotonic())
        resp = await asyncio.wait_for(queue.get(), timeout=rem)
        if resp.startswith(prefix):
            return resp
    raise asyncio.TimeoutError(f"Timed out waiting for {prefix.hex(' ').upper()}")


async def clear_device(
    dev: object,
    label: str,
    packets: list[bytes],
    color: str,
    confirm_timeout: float,
    delay_ms: float,
    no_response: bool,
) -> bool:
    queue: asyncio.Queue[bytes] = asyncio.Queue()

    async with BleakClient(dev, timeout=20.0) as client:
        name = getattr(dev, "name", None) or "inkcard"
        print(f"\n=== {name} [{label}] (MTU={client.mtu_size}) ===")
        await client.start_notify(NUS_TX_NOTIFY, lambda _s, d: queue.put_nowait(bytes(d)))
        try:
            await asyncio.sleep(0.2)

            # 1. Clear all stored carousel images
            drain(queue)
            await client.write_gatt_char(NUS_RX_WRITE, bytes([0xAC, 0x21, 0xCA]), response=True)
            clear_resp = await wait_for_prefix(queue, bytes([0xAC, 0x21, 0xCA]), 6.0)
            print(f"  AC 21 CA (clear carousel) -> {clear_resp.hex(' ').upper()}")
            if not clear_resp.endswith(b"\x00"):
                print("  ERROR: Carousel clear returned non-zero status.")
                return False

            # 2. Query capabilities & select mode=0, idx=0
            drain(queue)
            cap_cmd = bytes([0xAC, 0x20, 0xCA, 0x04, 0x00, 0x00, 0x00, 0x00])
            await client.write_gatt_char(NUS_RX_WRITE, cap_cmd, response=True)
            cap_resp = await wait_for_prefix(queue, bytes([0xAC, 0x20, 0xCA]), 6.0)
            if len(cap_resp) >= 18:
                batt = cap_resp[12] & 0x7F
                stored = (cap_resp[14] << 8) | cap_resp[15]
                max_imgs = (cap_resp[16] << 8) | cap_resp[17]
                print(f"  Capability after clear: batt={batt}%, stored={stored}/{max_imgs}")
            else:
                print(f"  AC 20 CA -> {cap_resp.hex(' ').upper()}")

            # Wait briefly for ready ACK (AC 2F CA 00) if emitted
            try:
                ready = await wait_for_prefix(queue, bytes([0xAC, 0x2F, 0xCA]), 3.0)
                print(f"  Ready status: {ready.hex(' ').upper()}")
                if ready.endswith(b"\x01"):
                    print("  ERROR: Device reported busy (AC 2F CA 01).")
                    return False
            except asyncio.TimeoutError:
                pass

            # 3. Upload solid blank image
            t0 = time.monotonic()
            total = len(packets)
            print(f"  Uploading solid {color} image ({total} packets, response={not no_response})...")
            for i, pkt in enumerate(packets, start=1):
                await client.write_gatt_char(NUS_RX_WRITE, pkt, response=not no_response)
                if delay_ms > 0:
                    await asyncio.sleep(delay_ms / 1000.0)
                if i % 128 == 0 or i == total:
                    print(f"    {i}/{total} ({i * 100 // total}%) — {time.monotonic() - t0:.1f}s")

            # 4. Wait for refresh completion notify (91 02 00 ...)
            print(f"  Waiting up to {confirm_timeout:.0f}s for 91 02 00 completion notify...")
            comp = await wait_for_prefix(queue, bytes([0x91, 0x02, 0x00]), confirm_timeout)
            status = comp[2] if len(comp) >= 3 else -1
            print(f"  <- completion notify: {comp.hex(' ').upper()} (status={status})")
            return status == 0
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)


async def run(args: argparse.Namespace) -> int:
    packets = build_solid_packets(args.color)
    print(f"Prepared solid {args.color} ({WIDTH}x{HEIGHT}): {RAW_BYTES}B -> {len(packets)} packets ({len(packets[0])}B each)")

    if args.dry_run:
        print("Dry run complete; no BLE connection made.")
        return 0

    targets = resolve_targets(args.target)
    print(f"Scanning up to {args.timeout:.0f}s for {', '.join(targets.values())}...")
    found = await find_target_devices(targets, args.timeout)
    if not found:
        print("No matching devices found.")
        return 1

    all_ok = True
    for mac, label in targets.items():
        dev = found.get(mac)
        if not dev:
            print(f"  WARNING: {label} not found during scan.")
            all_ok = False
            continue
        ok = await clear_device(
            dev=dev,
            label=label,
            packets=packets,
            color=args.color,
            confirm_timeout=args.confirm_timeout,
            delay_ms=args.delay_ms,
            no_response=args.no_response,
        )
        all_ok = all_ok and ok
    return 0 if all_ok else 1


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Clear stored carousel images (AC 21 CA) and wipe the screen with a solid color."
    )
    parser.add_argument(
        "--target",
        default="INKCARD_MAC_1",
        help="Env var name in .env (e.g. INKCARD_MAC_1, INKCARD_MAC_2) or 'all' (default: INKCARD_MAC_1)",
    )
    parser.add_argument(
        "--color",
        choices=("white", "black"),
        default="white",
        help="Blank fill color to upload after clearing (default: white)",
    )
    parser.add_argument("--timeout", type=float, default=25.0, help="Scan timeout in seconds (default: 25)")
    parser.add_argument(
        "--confirm-timeout",
        type=float,
        default=45.0,
        help="Refresh confirm timeout in seconds (default: 45)",
    )
    parser.add_argument("--delay-ms", type=float, default=0.0, help="Inter-packet delay in ms (default: 0)")
    parser.add_argument("--no-response", action="store_true", help="Use write-without-response")
    parser.add_argument("--dry-run", action="store_true", help="Build packets only; do not connect")
    args = parser.parse_args()
    return asyncio.run(run(args))


if __name__ == "__main__":
    raise SystemExit(main())
