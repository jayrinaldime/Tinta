#!/usr/bin/env python3
"""Scan for the configured MemoInk / inkcard-A0-6 Bluetooth E-Ink displays.

Reads target device identifiers from `.env` at the project root so no real
MAC addresses are hardcoded in tracked files. On macOS CoreBluetooth hides
the peripheral's MAC address behind a UUID, so this script also parses the
embedded MAC from BLE manufacturer data (`sdk` and `inkcard-reversed` formats).
"""

from __future__ import annotations

import argparse
import asyncio
import os
import pathlib
from dataclasses import dataclass, field
from typing import Any

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

PROJECT_ROOT = pathlib.Path(__file__).resolve().parent.parent
COLOR_TYPE_MAP: dict[int, int] = {
    0: 2,
    1: 3,
    2: 4,
    4: 6,
    8: 7,
    16: 6,
    32: 4,
    48: 6,
}
VALID_COLOR_TYPES = set(COLOR_TYPE_MAP.keys())


def load_dotenv(path: pathlib.Path) -> None:
    """Minimal stdlib .env loader (does not overwrite existing env vars)."""
    if not path.is_file():
        return
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        value = value.strip().strip('"').strip("'")
        os.environ.setdefault(key, value)


def normalize_mac(mac: str) -> str:
    """Normalize a MAC string to AA:BB:CC:DD:EE:FF uppercase."""
    hex_only = "".join(ch for ch in mac if ch in "0123456789abcdefABCDEF").upper()
    if len(hex_only) != 12:
        return ""
    return ":".join(hex_only[i : i + 2] for i in range(0, 12, 2))


def format_mac_bytes(data: bytes | list[int], reverse: bool = False) -> str:
    seq = list(data)[::-1] if reverse else list(data)
    if len(seq) != 6:
        return ""
    return ":".join(f"{b:02X}" for b in seq)


def is_valid_mac(mac: str) -> bool:
    hex_only = mac.replace(":", "")
    return len(hex_only) == 12 and hex_only not in ("000000000000", "FFFFFFFFFFFF")


def _pick_mac(raw6: bytes, expected_macs: set[str], default_reverse: bool) -> str:
    fwd = format_mac_bytes(raw6, reverse=False)
    rev = format_mac_bytes(raw6, reverse=True)
    if fwd in expected_macs:
        return fwd
    if rev in expected_macs:
        return rev
    return rev if default_reverse else fwd


def parse_sdk_adv(buf: bytes, expected_macs: set[str]) -> dict[str, Any] | None:
    """Parse `sdk` manufacturer-data format (`0x91 0x00 ... 0x19`)."""
    for n in range(6, len(buf) - 11):
        if buf[n] != 0x91 or buf[n + 1] != 0x00 or buf[n + 11] != 0x19:
            continue
        label_mac = _pick_mac(buf[n - 6 : n], expected_macs, default_reverse=False)
        if not is_valid_mac(label_mac):
            continue
        screen_type = buf[n + 2]
        color_type = buf[n + 3]
        width = (buf[n + 4] << 8) | buf[n + 5]
        height = (buf[n + 6] << 8) | buf[n + 7]
        transfer_bytes = (buf[n + 8] << 8) | buf[n + 9]
        battery = buf[n + 10]
        return {
            "format": "sdk",
            "label_mac": label_mac,
            "battery": battery,
            "screen_type": screen_type,
            "is_dual_screen": screen_type == 0,
            "width": width,
            "height": height,
            "color_type": color_type,
            "color_num": COLOR_TYPE_MAP.get(color_type, 0),
            "transfer_bytes": transfer_bytes,
        }
    return None


def parse_inkcard_reversed_adv(buf: bytes, expected_macs: set[str]) -> dict[str, Any] | None:
    """Parse `inkcard-reversed` manufacturer-data format."""
    for n in range(8, len(buf) - 8):
        if buf[n] != 0x91:
            continue
        battery = buf[n - 8]
        height = (buf[n - 6] << 8) | buf[n - 7]
        width = (buf[n - 4] << 8) | buf[n - 5]
        color_type = buf[n - 3]
        screen_type = buf[n - 2]
        label_mac = _pick_mac(buf[n + 1 : n + 7], expected_macs, default_reverse=True)
        valid_dims = 0 < width <= 2000 and 0 < height <= 2000
        has_tail = buf[n + 7] == 0x0F and buf[n + 8] == 0x7E
        if (valid_dims or has_tail) and battery <= 100 and color_type in VALID_COLOR_TYPES and is_valid_mac(label_mac):
            return {
                "format": "inkcard-reversed",
                "label_mac": label_mac,
                "battery": battery,
                "screen_type": screen_type,
                "is_dual_screen": screen_type == 0,
                "width": width if valid_dims else 0,
                "height": height if valid_dims else 0,
                "color_type": color_type,
                "color_num": COLOR_TYPE_MAP.get(color_type, 0),
                "transfer_bytes": 0,
            }
    return None


def parse_fw_version(buf: bytes) -> str:
    """Decode firmware version after marker `0xB9 0x05` + 6-byte MAC."""
    for i in range(len(buf) - 8):
        if buf[i] == 0xB9 and buf[i + 1] == 0x05:
            tail = [b for b in buf[i + 8 : i + 11] if b != 0xFF]
            if not tail:
                return ""
            if len(tail) >= 3 and any(b != 0 for b in tail[:3]):
                return f"v{tail[2]}.{tail[1]}.{tail[0]}"
            if 0 < tail[0] <= 99:
                return f"v0.0.{tail[0]}"
    return ""


def find_mac_in_bytes(buf: bytes, target_macs: set[str]) -> str | None:
    """Fallback: check if any target MAC appears in forward or reversed order."""
    for mac in target_macs:
        raw = bytes.fromhex(mac.replace(":", ""))
        if raw in buf or raw[::-1] in buf:
            return mac
    return None


@dataclass
class SeenDevice:
    ble_address: str
    name: str
    rssi: int | None
    matched_reason: str = ""
    matched_mac: str = ""
    parsed: dict[str, Any] | None = None
    fw_version: str = ""
    service_uuids: list[str] = field(default_factory=list)
    mfg_hex: dict[int, str] = field(default_factory=dict)


def build_manufacturer_bytes(company_id: int, payload: bytes) -> bytes:
    """Reconstruct full manufacturer AD bytes (company ID LE + payload)."""
    return company_id.to_bytes(2, "little") + payload


async def scan(timeout: float, target_name: str, target_macs: dict[str, str], show_all: bool) -> int:
    expected_mac_set = set(target_macs.keys())
    target_name_lower = target_name.lower()
    seen: dict[str, SeenDevice] = {}

    def on_detect(device: BLEDevice, adv: AdvertisementData) -> None:
        name = adv.local_name or device.name or ""
        norm_addr = normalize_mac(device.address)

        parsed: dict[str, Any] | None = None
        fw_ver = ""
        matched_mac = ""
        reasons: list[str] = []

        if norm_addr and norm_addr in expected_mac_set:
            matched_mac = norm_addr
            reasons.append("address")

        mfg_hex: dict[int, str] = {}
        for cid, payload in (adv.manufacturer_data or {}).items():
            full = build_manufacturer_bytes(cid, payload)
            mfg_hex[cid] = payload.hex(" ").upper()
            if parsed is None:
                parsed = parse_inkcard_reversed_adv(full, expected_mac_set) or parse_sdk_adv(
                    full, expected_mac_set
                )
            if not fw_ver:
                fw_ver = parse_fw_version(full)
            if not matched_mac:
                found = find_mac_in_bytes(full, expected_mac_set)
                if found:
                    matched_mac = found
                    reasons.append("mfg-mac")

        if parsed and parsed["label_mac"] in expected_mac_set:
            matched_mac = parsed["label_mac"]
            if "mfg-parsed" not in reasons:
                reasons.append("mfg-parsed")

        if target_name_lower and target_name_lower in name.lower():
            reasons.append("name")
        elif "inkcard" in name.lower() or "memoink" in name.lower():
            reasons.append("brand")

        if not reasons and not show_all:
            return

        rec = seen.get(device.address)
        if rec is None:
            rec = SeenDevice(
                ble_address=device.address,
                name=name or "(unnamed)",
                rssi=adv.rssi,
            )
            seen[device.address] = rec

        if name:
            rec.name = name
        if adv.rssi is not None:
            rec.rssi = adv.rssi
        if reasons:
            rec.matched_reason = ",".join(sorted(set(rec.matched_reason.split(",") + reasons) - {""}))
        if matched_mac:
            rec.matched_mac = matched_mac
        if parsed:
            rec.parsed = parsed
        if fw_ver:
            rec.fw_version = fw_ver
        if adv.service_uuids:
            rec.service_uuids = sorted(set(rec.service_uuids) | set(adv.service_uuids))
        if mfg_hex:
            rec.mfg_hex.update(mfg_hex)

    print(f"Scanning for BLE devices for {timeout:.0f}s...")
    print(f"  Target name : {target_name or '(any)'}")
    for label, mac in ((v, k) for k, v in target_macs.items()):
        print(f"  Target {label}: {mac}")
    print()

    scanner = BleakScanner(detection_callback=on_detect)
    await scanner.start()
    try:
        await asyncio.sleep(timeout)
    finally:
        await scanner.stop()

    matched = [d for d in seen.values() if d.matched_reason]
    matched.sort(key=lambda d: (d.matched_mac == "", d.rssi is None, -(d.rssi or -999)))

    if not matched:
        print("No matching MemoInk / inkcard devices detected.")
    else:
        print(f"Detected {len(matched)} matching device(s):\n")
        for d in matched:
            label = target_macs.get(d.matched_mac, "unlisted")
            print(f"- {d.name} [{label}]")
            print(f"    BLE Address/UUID : {d.ble_address}")
            print(f"    Match Reason     : {d.matched_reason}")
            if d.matched_mac:
                print(f"    Matched MAC      : {d.matched_mac}")
            print(f"    RSSI             : {d.rssi} dBm")
            if d.parsed:
                p = d.parsed
                dims = f"{p['width']}x{p['height']}" if p["width"] and p["height"] else "unknown"
                print(
                    f"    Adv Format       : {p['format']} | label_mac={p['label_mac']} | "
                    f"battery={p['battery']}% | {dims} | "
                    f"colorType={p['color_type']} ({p['color_num']} colors) | "
                    f"screenType={p['screen_type']}"
                )
            if d.fw_version:
                print(f"    FW Version       : {d.fw_version}")
            if d.service_uuids:
                print(f"    Service UUIDs    : {', '.join(d.service_uuids)}")
            for cid, hx in d.mfg_hex.items():
                print(f"    Mfg Data 0x{cid:04X}  : {hx}")
            print()

    found_macs = {d.matched_mac for d in matched if d.matched_mac in expected_mac_set}
    missing = [(v, k) for k, v in target_macs.items() if k not in found_macs]
    print(f"Summary: {len(found_macs)}/{len(target_macs)} configured device(s) matched by MAC.")
    if missing:
        for label, mac in missing:
            print(f"  Missing {label}: {mac}")
    else:
        print("  All configured devices detected!")

    if show_all:
        others = [d for d in seen.values() if not d.matched_reason]
        others.sort(key=lambda d: -(d.rssi or -999))
        print(f"\nOther nearby BLE devices ({len(others)}):")
        for d in others[:25]:
            print(f"  {d.rssi:>4} dBm | {d.name:<28} | {d.ble_address}")

    return 0 if (not target_macs or len(found_macs) == len(target_macs)) else 1


def main() -> int:
    load_dotenv(PROJECT_ROOT / ".env")
    parser = argparse.ArgumentParser(description="Scan for MemoInk / inkcard-A0-6 BLE displays.")
    parser.add_argument("--timeout", type=float, default=15.0, help="Scan duration in seconds (default: 15)")
    parser.add_argument("--all", action="store_true", help="Also list other nearby BLE devices")
    args = parser.parse_args()

    target_name = os.environ.get("INKCARD_NAME", "inkcard-A0-6").strip()
    target_macs: dict[str, str] = {}
    for key in sorted(os.environ):
        if key.startswith("INKCARD_MAC"):
            norm = normalize_mac(os.environ[key])
            if norm:
                target_macs[norm] = key

    return asyncio.run(scan(timeout=args.timeout, target_name=target_name, target_macs=target_macs, show_all=args.all))


if __name__ == "__main__":
    raise SystemExit(main())
