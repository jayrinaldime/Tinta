#!/usr/bin/env python3
"""Query hardware capabilities from Inkcard-A0-6 displays over Nordic UART (NUS).

Sends `AC 20 CA 04 00 00 00 00` to `6e400002` and decodes the `AC 20 CA ...`
notification returned on `6e400003`.
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
import sys
from typing import Any

from bleak import BleakClient
from bleak.backends.device import BLEDevice

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from inspect_gatt import find_target_devices  # noqa: E402
from scan_devices import COLOR_TYPE_MAP, PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402

NUS_TX_NOTIFY = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
NUS_RX_WRITE = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
CAPABILITY_QUERY_CMD = bytes([0xAC, 0x20, 0xCA, 0x04, 0x00, 0x00, 0x00, 0x00])


def parse_capability_response(data: bytes) -> dict[str, Any] | None:
    if len(data) < 14 or data[:3] != bytes([0xAC, 0x20, 0xCA]):
        return None
    color_type = data[5]
    return {
        "raw": data.hex(" ").upper(),
        "length": len(data),
        "payload_len": data[3],
        "screen_type": data[4],
        "color_type": color_type,
        "color_num": COLOR_TYPE_MAP.get(color_type, 0),
        "width": (data[6] << 8) | data[7],
        "height": (data[8] << 8) | data[9],
        "packet_content_bytes": (data[10] << 8) | data[11],
        "battery": data[12] & 0x7F,
        "is_busy": bool(data[12] & 0x80),
        "is_fast_send_mode": data[13] == 1,
    }


async def query_device(label: str, mac: str, device: BLEDevice, response: bool, wait_sec: float) -> bool:
    print(f"=== {device.name or 'inkcard'} [{label}] ({mac}) ===")
    got_event = asyncio.Event()
    received: list[bytes] = []

    def on_notify(_sender: Any, data: bytearray) -> None:
        raw = bytes(data)
        received.append(raw)
        print(f"  <- notify ({len(raw)}B): {raw.hex(' ').upper()}")
        if raw[:3] == bytes([0xAC, 0x20, 0xCA]):
            got_event.set()

    async with BleakClient(device, timeout=20.0) as client:
        print(f"  Connected (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, on_notify)
        try:
            await asyncio.sleep(0.2)
            print(f"  -> write  ({len(CAPABILITY_QUERY_CMD)}B, response={response}): {CAPABILITY_QUERY_CMD.hex(' ').upper()}")
            await client.write_gatt_char(NUS_RX_WRITE, CAPABILITY_QUERY_CMD, response=response)
            try:
                await asyncio.wait_for(got_event.wait(), timeout=wait_sec)
            except asyncio.TimeoutError:
                print(f"  Timed out after {wait_sec:.1f}s waiting for AC 20 CA response.")
                return False
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)

    parsed = None
    for pkt in received:
        parsed = parse_capability_response(pkt)
        if parsed:
            break

    if not parsed:
        print("  Received notification(s), but none matched AC 20 CA (>= 14 bytes).")
        return False

    print("  Decoded capabilities:")
    print(f"    Resolution          : {parsed['width']} x {parsed['height']} px")
    print(f"    Color Type          : {parsed['color_type']} ({parsed['color_num']} colors)")
    print(f"    Screen Type         : {parsed['screen_type']}")
    print(f"    Packet Content Bytes: {parsed['packet_content_bytes']}")
    print(f"    Battery             : {parsed['battery']}%")
    print(f"    Busy                : {parsed['is_busy']}")
    print(f"    Fast Send Mode      : {parsed['is_fast_send_mode']}")
    print(f"    Header payload_len  : {parsed['payload_len']} (actual packet: {parsed['length']}B)")
    print()
    return True


async def main_async(target_filter: str, scan_timeout: float, wait_sec: float, response: bool) -> int:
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

    print(f"Scanning up to {scan_timeout:.0f}s for {', '.join(target_macs.values())}...")
    found = await find_target_devices(target_macs, scan_timeout)
    if not found:
        print("No target devices found.")
        return 1

    ok_count = 0
    for mac, label in target_macs.items():
        dev = found.get(mac)
        if dev is None:
            print(f"Missing {label} ({mac})")
            continue
        if await query_device(label, mac, dev, response=response, wait_sec=wait_sec):
            ok_count += 1

    return 0 if ok_count == len(target_macs) else 1


def main() -> int:
    parser = argparse.ArgumentParser(description="Query Inkcard-A0-6 capabilities over NUS.")
    parser.add_argument("--target", default="all", help="INKCARD_MAC_1, INKCARD_MAC_2, or all (default: all)")
    parser.add_argument("--timeout", type=float, default=25.0, help="Scan timeout in seconds (default: 25)")
    parser.add_argument("--wait", type=float, default=6.0, help="Notify wait timeout in seconds (default: 6)")
    parser.add_argument("--no-response", action="store_true", help="Use write-without-response instead of write")
    args = parser.parse_args()
    return asyncio.run(main_async(args.target, args.timeout, args.wait, response=not args.no_response))


if __name__ == "__main__":
    raise SystemExit(main())
