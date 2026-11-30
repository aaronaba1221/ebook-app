#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""UV-P01: the six bundled theme packs in an APK (assets/themes/) must be
<= 2.20 MB SI (2,200,000 bytes, uncompressed / raw). Warn if the total grows
more than 5% over the original 2,132,448 byte baseline (PICKER_SPEC §8).

Usage:
  python3 scripts/check-uv-p01.py --self-test
  python3 scripts/check-uv-p01.py --apk app-free-release-unsigned.apk [--apk other.apk]
  python3 scripts/check-uv-p01.py --tree ui/theme/src/main/assets/themes
Exit 0 ok (warn still exits 0), 1 over budget, 2 usage.
"""
from __future__ import annotations

import argparse
import io
import sys
import tempfile
import zipfile
from pathlib import Path

# 2.20 MB SI, as confirmed by Wren 2026-11-27 (qa/ui-visual-qa.md UV-P01).
LIMIT_BYTES = 2_200_000
BASELINE_BYTES = 2_132_448
WARN_GROWTH = 0.05
ASSET_PREFIX = "assets/themes/"


def sum_tree(root: Path) -> tuple[int, int]:
    total = 0
    n = 0
    for p in root.rglob("*"):
        if p.is_file():
            total += p.stat().st_size
            n += 1
    return total, n


def sum_apk(apk: Path) -> tuple[int, int]:
    total = 0
    n = 0
    with zipfile.ZipFile(apk) as z:
        for info in z.infolist():
            name = info.filename
            if name.endswith("/") or not name.startswith(ASSET_PREFIX):
                continue
            total += info.file_size
            n += 1
    return total, n


def verdict(label: str, total: int, n: int) -> list[str]:
    fails = []
    mb = total / 1_000_000
    print(f"{label}: assets/themes/ {n} files, {total} B raw ({mb:.3f} MB SI); limit {LIMIT_BYTES} B")
    if n == 0:
        fails.append(f"{label}: no {ASSET_PREFIX} entries (or tree empty)")
        return fails
    if total > LIMIT_BYTES:
        fails.append(f"{label}: {total} B exceeds UV-P01 limit {LIMIT_BYTES} B (2.20 MB SI)")
    growth = (total - BASELINE_BYTES) / BASELINE_BYTES
    if growth > WARN_GROWTH:
        print(f"WARN {label}: {growth*100:.3f}% over the {BASELINE_BYTES} B baseline (warn at 5%)")
    return fails


def self_test() -> int:
    root = Path(tempfile.mkdtemp(prefix="uvp01-"))
    themes = root / "themes" / "midnight-stacks"
    themes.mkdir(parents=True)
    # just under the limit
    (themes / "a.webp").write_bytes(b"x" * 1_000_000)
    (themes / "theme.json").write_bytes(b"{}")
    total, n = sum_tree(root / "themes")
    # reuse sum_tree by temporarily pointing - we test verdict + apk path
    apk = root / "ok.apk"
    with zipfile.ZipFile(apk, "w") as z:
        z.writestr("assets/themes/midnight-stacks/a.webp", b"x" * 1_000_000)
        z.writestr("assets/themes/midnight-stacks/theme.json", b"{}")
        z.writestr("assets/other.bin", b"y" * 3_000_000)
    total, n = sum_apk(apk)
    if total != 1_000_002 or n != 2:
        print("FAIL self-test: expected 1000002/2, got", total, n)
        return 1
    fails = verdict(str(apk), total, n)
    if fails:
        print("FAIL self-test: under-budget APK failed:", fails)
        return 1
    over = root / "over.apk"
    with zipfile.ZipFile(over, "w") as z:
        z.writestr("assets/themes/pack/a.webp", b"x" * (LIMIT_BYTES + 1))
    total, n = sum_apk(over)
    fails = verdict(str(over), total, n)
    if not any("exceeds UV-P01" in f for f in fails):
        print("FAIL self-test: over-budget APK not reported:", fails)
        return 1
    empty = root / "empty.apk"
    with zipfile.ZipFile(empty, "w") as z:
        z.writestr("assets/LICENSE", b"x")
    total, n = sum_apk(empty)
    fails = verdict(str(empty), total, n)
    if not any("no assets/themes/" in f for f in fails):
        print("FAIL self-test: empty themes not reported:", fails)
        return 1
    print("check-uv-p01 self-test: ok")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--self-test", action="store_true")
    ap.add_argument("--apk", action="append", default=[], type=Path)
    ap.add_argument("--tree", type=Path)
    args = ap.parse_args()
    if args.self_test:
        return self_test()
    if not args.apk and not args.tree:
        print(__doc__)
        return 2
    fails: list[str] = []
    if args.tree:
        if not args.tree.is_dir():
            fails.append(f"{args.tree}: directory not found")
        else:
            total, n = sum_tree(args.tree)
            fails.extend(verdict(str(args.tree), total, n))
    for apk in args.apk:
        if not apk.is_file():
            fails.append(f"{apk}: file not found")
            continue
        total, n = sum_apk(apk)
        fails.extend(verdict(str(apk), total, n))
    for f in fails:
        print("FAIL", f)
    print("check-uv-p01:", "FAIL" if fails else "ok")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
