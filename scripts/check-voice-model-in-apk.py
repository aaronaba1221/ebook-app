#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Gate the candidate model.ort against a declared VOICE_MODEL mode.

VOICE_MODEL or --mode must be exactly ``required`` or ``none`` (no default):

- required: each APK (and optional --tree) must contain model.ort with the
  sha256 in scripts/voice-model-pin.env.
- none: model.ort must be absent from each APK and from --tree.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import sys
import tempfile
import zipfile
from pathlib import Path

ASSET = "assets/voice/candidate/model.ort"
TREE_NAME = "model.ort"
PIN = Path(__file__).resolve().parent / "voice-model-pin.env"


def pin_sha256() -> str:
    for line in PIN.read_text().splitlines():
        if line.startswith("VOICE_MODEL_SHA256="):
            return line.split("=", 1)[1].strip()
    raise SystemExit(
        "check-voice-model-in-apk: missing VOICE_MODEL_SHA256 in voice-model-pin.env"
    )


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def resolve_mode(cli: str | None) -> str:
    env = os.environ.get("VOICE_MODEL")
    if cli and env and cli != env:
        raise SystemExit(
            f"check-voice-model-in-apk: --mode {cli} != VOICE_MODEL={env}"
        )
    mode = cli or env
    if mode not in ("required", "none"):
        raise SystemExit(
            "check-voice-model-in-apk: set --mode or VOICE_MODEL to required or none (no default)"
        )
    return mode


def check_apk(apk: Path, mode: str, want: str) -> None:
    with zipfile.ZipFile(apk) as zf:
        names = zf.namelist()
        present = ASSET in names
        data = zf.read(ASSET) if present else b""
        info = zf.getinfo(ASSET) if present else None
    if mode == "none":
        if present:
            raise SystemExit(f"FAIL {apk.name}: {ASSET} present but VOICE_MODEL=none")
        print(f"ok  {apk.name}: {ASSET} absent (VOICE_MODEL=none)")
        return
    if not present:
        raise SystemExit(f"FAIL {apk.name}: missing {ASSET}")
    assert info is not None
    got = sha256_bytes(data)
    if got != want:
        raise SystemExit(f"FAIL {apk.name}: {ASSET} sha256 {got} != {want}")
    stored = "stored" if info.compress_type == 0 else f"compressed({info.compress_type})"
    print(f"ok  {apk.name}: {ASSET}  {info.file_size:,} B  {stored}  sha256 {got}")


def check_tree(tree: Path, mode: str, want: str) -> None:
    path = tree / TREE_NAME if tree.is_dir() else tree
    present = path.is_file()
    if mode == "none":
        if present:
            raise SystemExit(
                f"FAIL tree {path}: {TREE_NAME} present but VOICE_MODEL=none"
            )
        print(f"ok  tree {tree}: {TREE_NAME} absent (VOICE_MODEL=none)")
        return
    if not present:
        raise SystemExit(f"FAIL tree {path}: missing {TREE_NAME}")
    data = path.read_bytes()
    got = sha256_bytes(data)
    if got != want:
        raise SystemExit(f"FAIL tree {path}: sha256 {got} != {want}")
    print(f"ok  tree {path}: {len(data):,} B  sha256 {got}")


def self_test() -> None:
    want = pin_sha256()
    # Mode resolution
    os.environ.pop("VOICE_MODEL", None)
    try:
        resolve_mode(None)
    except SystemExit:
        pass
    else:
        raise SystemExit("self-test: unset mode must fail")
    os.environ["VOICE_MODEL"] = "required"
    if resolve_mode(None) != "required":
        raise SystemExit("self-test: env required failed")
    try:
        resolve_mode("none")
    except SystemExit:
        pass
    else:
        raise SystemExit("self-test: conflicting --mode/env must fail")
    os.environ.pop("VOICE_MODEL", None)

    payload = b"voice-model-gate-self-test\n"
    payload_sha = sha256_bytes(payload)
    with tempfile.TemporaryDirectory() as raw:
        tmp = Path(raw)
        # APK with model
        with_model = tmp / "with.apk"
        with zipfile.ZipFile(with_model, "w") as zf:
            zf.writestr(ASSET, payload)
        # APK without model
        without = tmp / "without.apk"
        with zipfile.ZipFile(without, "w") as zf:
            zf.writestr("assets/voice/candidate/tokens.txt", b"ok\n")
        tree_present = tmp / "tree-yes"
        tree_present.mkdir()
        (tree_present / TREE_NAME).write_bytes(payload)
        tree_absent = tmp / "tree-no"
        tree_absent.mkdir()

        check_apk(without, "none", want)
        check_tree(tree_absent, "none", want)
        try:
            check_apk(with_model, "none", want)
        except SystemExit:
            pass
        else:
            raise SystemExit("self-test: none must fail when APK has the model")
        try:
            check_tree(tree_present, "none", want)
        except SystemExit:
            pass
        else:
            raise SystemExit("self-test: none must fail when tree has the model")

        check_apk(with_model, "required", payload_sha)
        check_tree(tree_present, "required", payload_sha)
        try:
            check_apk(without, "required", payload_sha)
        except SystemExit:
            pass
        else:
            raise SystemExit("self-test: required must fail when APK lacks the model")
        try:
            check_apk(with_model, "required", want)
        except SystemExit:
            pass
        else:
            raise SystemExit("self-test: required must fail on a sha mismatch")
    print("ok  self-test")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--mode",
        choices=("required", "none"),
        help="declared packaging mode; defaults to $VOICE_MODEL, which has no default",
    )
    parser.add_argument(
        "--tree",
        action="append",
        default=[],
        type=Path,
        help="candidate asset directory (or model.ort path) to check the same way as an APK",
    )
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="run built-in checks, then exit unless APKs or --tree are also given",
    )
    parser.add_argument("apk", nargs="*", type=Path)
    args = parser.parse_args()
    if args.self_test:
        self_test()
        if not args.apk and not args.tree:
            return 0
    mode = resolve_mode(args.mode)
    want = pin_sha256()
    if not args.apk and not args.tree:
        raise SystemExit("check-voice-model-in-apk: pass one or more APKs and/or --tree")
    for tree in args.tree:
        check_tree(tree, mode, want)
    for apk in args.apk:
        if not apk.is_file():
            raise SystemExit(f"FAIL: not a file: {apk}")
        check_apk(apk, mode, want)
    return 0


if __name__ == "__main__":
    sys.exit(main())
