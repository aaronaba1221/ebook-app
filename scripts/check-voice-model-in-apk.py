#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fail unless each APK contains the sha256-pinned candidate model.ort."""
from __future__ import annotations

import argparse
import hashlib
import sys
import zipfile
from pathlib import Path

ASSET = "assets/voice/candidate/model.ort"
PIN = Path(__file__).resolve().parent / "voice-model-pin.env"


def pin_sha256() -> str:
    for line in PIN.read_text().splitlines():
        if line.startswith("VOICE_MODEL_SHA256="):
            return line.split("=", 1)[1].strip()
    raise SystemExit("check-voice-model-in-apk: missing VOICE_MODEL_SHA256 in voice-model-pin.env")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def check(apk: Path, want: str) -> None:
    with zipfile.ZipFile(apk) as zf:
        if ASSET not in zf.namelist():
            raise SystemExit(f"FAIL {apk.name}: missing {ASSET}")
        info = zf.getinfo(ASSET)
        data = zf.read(ASSET)
    got = sha256_bytes(data)
    if got != want:
        raise SystemExit(f"FAIL {apk.name}: {ASSET} sha256 {got} != {want}")
    stored = "stored" if info.compress_type == 0 else f"compressed({info.compress_type})"
    print(
        f"ok  {apk.name}: {ASSET}  {info.file_size:,} B  {stored}  sha256 {got}"
    )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", nargs="+", type=Path)
    args = parser.parse_args()
    want = pin_sha256()
    for apk in args.apk:
        if not apk.is_file():
            raise SystemExit(f"FAIL: not a file: {apk}")
        check(apk, want)
    return 0


if __name__ == "__main__":
    sys.exit(main())
