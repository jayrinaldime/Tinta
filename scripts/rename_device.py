#!/usr/bin/env python3
"""Test & verify renaming an Inkcard-A0-6 display's advertised Bluetooth name over NUS.

Protocol candidates from official MemoInk `app-service.js`:
  1. Xiao / inkcard-A0-6 (padded):   AC 30 CA 0B <11 UTF-8 bytes, 0x20 space-padded>
     Expected ACK:                   AC 30 CA <status> (0x00 = success)
  2. Xiao / inkcard-A0-6 (unpadded): AC 30 CA <len> <UTF-8 bytes>
  3. Legacy non-xiao:                AC 07 <len> <UTF-8 bytes> CA
     Expected ACK:                   91 07 <status> 19 (0x00 = success)

Usage:
  python3 scripts/rename_device.py --target INKCARD_MAC_1 --name "Inkcard-1"
  python3 scripts/rename_device.py --target INKCARD_MAC_1 --name "Inkcard-1" --probe
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
import sys
from typing import Any

from bleak import BleakClient, BleakScanner
from bleak.backends.device import BLEDevice

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from inspect_gatt import find_target_devices  # noqa: E402
from query_capabilities import CAPABILITY_QUERY_CMD, NUS_RX_WRITE, NUS_TX_NOTIFY, parse_capability_response  # noqa: E402
from scan_devices import PROJECT_ROOT, load_dotenv, normalize_mac  # noqa: E402

MAX_NAME_BYTES = 11


def build_xiao_padded(name_bytes: bytes) -> bytes:
    padded = name_bytes.ljust(MAX_NAME_BYTES, b" ")
    return bytes([0xAC, 0x30, 0xCA, len(padded)]) + padded


def build_xiao_unpadded(name_bytes: bytes) -> bytes:
    return bytes([0xAC, 0x30, 0xCA, len(name_bytes)]) + name_bytes


def build_legacy_cmd(name_bytes: bytes) -> bytes:
    return bytes([0xAC, 0x07, len(name_bytes)]) + name_bytes + bytes([0xCA])


async def send_and_log(
    client: BleakClient,
    label: str,
    cmd: bytes,
    write_with_response: bool,
    wait_sec: float,
    received: list[bytes],
    notify_event: asyncio.Event,
) -> list[bytes]:
    received.clear()
    notify_event.clear()
    print(f"\n  [{label}] -> write ({len(cmd)}B, response={write_with_response}): {cmd.hex(' ').upper()}")
    await client.write_gatt_char(NUS_RX_WRITE, cmd, response=write_with_response)
    deadline = asyncio.get_running_loop().time() + wait_sec
    while asyncio.get_running_loop().time() < deadline:
        remaining = deadline - asyncio.get_running_loop().time()
        try:
            await asyncio.wait_for(notify_event.wait(), timeout=max(0.05, remaining))
            notify_event.clear()
            if received:
                last = received[-1]
                if last[:3] == bytes([0xAC, 0x30, 0xCA]) or (len(last) >= 4 and last[:2] == bytes([0x91, 0x07])):
                    break
        except asyncio.TimeoutError:
            break
    if not received:
        print(f"  [{label}] <- NO notification received within {wait_sec:.1f}s")
    return list(received)


async def rename_device(
    label: str,
    mac: str,
    device: BLEDevice,
    name: str,
    probe: bool,
    wait_sec: float,
) -> bool:
    name_bytes = name.encode("utf-8")
    print(f"=== {device.name or 'inkcard'} [{label}] ({mac}) -> '{name}' ({len(name_bytes)}B) ===")
    received: list[bytes] = []
    notify_event = asyncio.Event()

    def on_notify(_sender: Any, data: bytearray) -> None:
        raw = bytes(data)
        received.append(raw)
        print(f"  <- notify ({len(raw)}B): {raw.hex(' ').upper()}")
        notify_event.set()

    async with BleakClient(device, timeout=20.0) as client:
        print(f"  Connected (MTU={client.mtu_size})")
        await client.start_notify(NUS_TX_NOTIFY, on_notify)
        try:
            await asyncio.sleep(0.2)
            # Wake command session with capability query first
            caps_pkts = await send_and_log(
                client,
                "capability_handshake",
                CAPABILITY_QUERY_CMD,
                True,
                3.0,
                received,
                notify_event,
            )
            for pkt in caps_pkts:
                parsed = parse_capability_response(pkt)
                if parsed:
                    print(f"  Capabilities OK: battery={parsed['battery']}%, busy={parsed['is_busy']}")
                    break

            await asyncio.sleep(0.2)

            candidates: list[tuple[str, bytes, bool]] = [
                ("xiao_padded", build_xiao_padded(name_bytes), True),
            ]
            if probe:
                candidates.extend(
                    [
                        ("xiao_padded_no_resp", build_xiao_padded(name_bytes), False),
                        ("xiao_unpadded", build_xiao_unpadded(name_bytes), True),
                        ("legacy_ac07", build_legacy_cmd(name_bytes), False),
                    ]
                )

            for cand_label, cmd, resp in candidates:
                pkts = await send_and_log(client, cand_label, cmd, resp, wait_sec, received, notify_event)
                for pkt in pkts:
                    if pkt[:3] == bytes([0xAC, 0x30, 0xCA]):
                        status = pkt[3] if len(pkt) >= 4 else None
                        if status == 0x00:
                            print(f"  SUCCESS ({cand_label}): display ACKed rename (status=0x00)!")
                            return True
                        print(f"  REJECTED ({cand_label}): status={status}")
                    elif len(pkt) >= 4 and pkt[:2] == bytes([0x91, 0x07]) and pkt[3] == 0x19:
                        status = pkt[2]
                        if status == 0x00:
                            print(f"  SUCCESS ({cand_label}): display ACKed legacy rename (status=0x00)!")
                            return True
                        print(f"  REJECTED ({cand_label}): status={status}")
        finally:
            await client.stop_notify(NUS_TX_NOTIFY)
    return False


async def verify_scan(mac: str, scan_timeout: float = 8.0) -> None:
    print(f"\nScanning up to {scan_timeout:.0f}s to verify advertised name for {mac}...")
    devices = await BleakScanner.discover(timeout=scan_timeout, return_adv=True)
    for dev, adv in devices.values():
        if normalize_mac(dev.address) == mac:
            print(f"  Found: address={dev.address}, name={dev.name!r}, local_name={adv.local_name!r}")
            return
    print("  Device not seen in verification scan (it may still be sleeping/advertising slowly).")


async def main_async(args: argparse.Namespace) -> int:
    name = args.name.strip()
    name_bytes = name.encode("utf-8")
    if not (1 <= len(name_bytes) <= MAX_NAME_BYTES):
        print(f"Error: name must be 1..{MAX_NAME_BYTES} UTF-8 bytes (got {len(name_bytes)} bytes).")
        return 1

    if not any(k in name.upper() for k in ("INKCARD", "IOT", "XIAO", "MEMOINK")):
        print(
            "Warning: name does not contain 'Inkcard'/'IOT'/'XIAO'/'MemoInk'. "
            "The official MemoInk app may filter it out during scans (Tinta still finds it by NUS UUID)."
        )

    load_dotenv(PROJECT_ROOT / ".env")
    target_macs: dict[str, str] = {}

    raw_target = args.target.strip()
    env_key = next((k for k in os.environ if k.lower() == raw_target.lower()), None)
    if env_key:
        norm = normalize_mac(os.environ[env_key])
        if norm:
            target_macs[norm] = env_key
    else:
        norm = normalize_mac(raw_target)
        if norm:
            target_macs[norm] = raw_target

    if not target_macs:
        print(f"Could not resolve target {raw_target!r}. Use INKCARD_MAC_1, INKCARD_MAC_2, or a MAC address.")
        return 1

    print(f"Scanning up to {args.scan_timeout:.0f}s for {', '.join(target_macs.values())}...")
    found = await find_target_devices(target_macs, args.scan_timeout)
    if not found:
        print("Target device not found.")
        return 1

    ok = False
    for mac, device in found.items():
        label = target_macs.get(mac, mac)
        ok = await rename_device(label, mac, device, name, args.probe, args.wait_sec)
        if args.verify_scan:
            await asyncio.sleep(1.5)
            await verify_scan(mac)
    return 0 if ok else 2


def main() -> int:
    parser = argparse.ArgumentParser(description="Rename an Inkcard-A0-6 display over BLE NUS.")
    parser.add_argument("--target", required=True, help="INKCARD_MAC_1, INKCARD_MAC_2, or BLE MAC address")
    parser.add_argument("--name", required=True, help="New BLE advertisement name (1..11 UTF-8 bytes)")
    parser.add_argument("--probe", action="store_true", help="Try alternative packet variants if primary times out")
    parser.add_argument("--verify-scan", action="store_true", help="Re-scan after renaming to check advertised name")
    parser.add_argument("--scan-timeout", type=float, default=12.0)
    parser.add_argument("--wait-sec", type=float, default=5.5)
    args = parser.parse_args()
    return asyncio.run(main_async(args))


if __name__ == "__main__":
    raise SystemExit(main())
