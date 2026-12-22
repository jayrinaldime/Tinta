#!/usr/bin/env python3
"""Read-only GATT service & characteristic inspector for MemoInk / inkcard-A0-6.

Discovers the configured device(s) from `.env` by embedded MAC in manufacturer
data, connects read-only, lists every GATT service/characteristic/descriptor,
and reads any characteristics advertising the `read` property.
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
import sys

from bleak import BleakClient, BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from scan_devices import (  # noqa: E402
    PROJECT_ROOT,
    build_manufacturer_bytes,
    find_mac_in_bytes,
    load_dotenv,
    normalize_mac,
)


def fmt_value(data: bytes) -> str:
    hx = data.hex(" ").upper()
    text = "".join(chr(b) if 32 <= b < 127 else "." for b in data)
    return f"{hx}  |  ascii: {text!r}"


async def find_target_devices(target_macs: dict[str, str], timeout: float) -> dict[str, BLEDevice]:
    expected = set(target_macs.keys())
    found: dict[str, BLEDevice] = {}

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        if len(found) == len(expected):
            return
        norm_addr = normalize_mac(device.address)
        if norm_addr in expected and norm_addr not in found:
            found[norm_addr] = device
            return
        for cid, payload in (adv.manufacturer_data or {}).items():
            full = build_manufacturer_bytes(cid, payload)
            mac = find_mac_in_bytes(full, expected)
            if mac and mac not in found:
                found[mac] = device
                return

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        elapsed = 0.0
        while elapsed < timeout and len(found) < len(expected):
            await asyncio.sleep(0.25)
            elapsed += 0.25
    finally:
        await scanner.stop()
    return found


async def inspect_device(label: str, mac: str, device: BLEDevice) -> None:
    print(f"=== {device.name or 'inkcard'} [{label}] ({mac}) ===")
    print(f"    CoreBluetooth UUID / Address: {device.address}")
    async with BleakClient(device, timeout=20.0) as client:
        print(f"    Connected: {client.is_connected} | MTU: {client.mtu_size}\n")
        for svc in client.services:
            print(f"[Service] {svc.uuid}  ({svc.description})")
            for char in svc.characteristics:
                props = ",".join(char.properties)
                print(f"  [Char] {char.uuid}  props=[{props}]  ({char.description})")
                if "read" in char.properties:
                    try:
                        val = await client.read_gatt_char(char.uuid)
                        print(f"         value ({len(val)}B): {fmt_value(val)}")
                    except Exception as exc:  # noqa: BLE001
                        print(f"         read error: {exc}")
                for desc in char.descriptors:
                    print(f"    [Desc] {desc.uuid}  ({desc.description})")
            print()


async def main_async(target_filter: str, timeout: float) -> int:
    load_dotenv(PROJECT_ROOT / ".env")
    target_macs: dict[str, str] = {}
    for key in sorted(os.environ):
        if key.startswith("INKCARD_MAC"):
            if target_filter != "all" and key.lower() != target_filter.lower():
                continue
            norm = normalize_mac(os.environ[key])
            if norm:
                target_macs[norm] = key

    if not target_macs:
        print(f"No matching INKCARD_MAC* entries found in .env for filter={target_filter!r}.")
        return 1

    print(f"Scanning up to {timeout:.0f}s for {', '.join(target_macs.values())}...")
    found = await find_target_devices(target_macs, timeout)
    if not found:
        print("No target devices found.")
        return 1

    for mac, label in ((m, l) for m, l in target_macs.items()):
        dev = found.get(mac)
        if dev is None:
            print(f"Missing {label} ({mac})")
            continue
        await inspect_device(label, mac, dev)
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Read-only GATT inspector for inkcard-A0-6.")
    parser.add_argument(
        "--target",
        default="INKCARD_MAC_1",
        help="Which .env key to inspect (e.g. INKCARD_MAC_1, INKCARD_MAC_2, or all). Default: INKCARD_MAC_1",
    )
    parser.add_argument("--timeout", type=float, default=15.0, help="Scan timeout in seconds (default: 15)")
    args = parser.parse_args()
    return asyncio.run(main_async(args.target, args.timeout))


if __name__ == "__main__":
    raise SystemExit(main())
