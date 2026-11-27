#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Complements scripts/check-16kb.sh (zip alignment + LOAD p_align only) with the GNU_RELRO rule from
https://developer.android.com/guide/practices/page-sizes ("Check the RELRO security flag", read 2026-11-27).
A 64-bit .so is compliant if it has no GNU_RELRO, or (RELRO.VirtAddr + RELRO.MemSiz) % 0x4000 == 0, or RELRO ends
exactly where its containing LOAD segment ends. NDK r27-and-older builds without the flexible-page-size flags can fail
this and SIGSEGV on 16 KB devices even with LOAD align 0x4000. 32-bit ABIs are reported, never failed (Play's rule is
for 64-bit devices). Fail-closed: an unparsable .so is a failure.
Usage: scripts/check-16kb-relro.py [apk ...]   (default: app/build/outputs/apk/*/*/*.apk)
"""
import glob, os, re, subprocess, sys, tempfile, zipfile
from pathlib import Path

os.chdir(Path(__file__).resolve().parent.parent)
sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "/workspace/android-sdk"
readelfs = sorted(glob.glob(f"{sdk}/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"))
if not readelfs:
    sys.exit(f"llvm-readelf not found under {sdk}/ndk")
READELF = readelfs[-1]
SEG = re.compile(r"^\s*(LOAD|GNU_RELRO)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)", re.I)

def check(so):
    out = subprocess.run([READELF, "-lW", so], capture_output=True, text=True).stdout
    loads, relro = [], None
    for line in out.splitlines():
        m = SEG.match(line)
        if m:
            kind, _off, va, _pa, _fs, ms = m.groups()
            va, ms = int(va, 16), int(ms, 16)
            if kind == "LOAD": loads.append((va, ms))
            else: relro = (va, ms)
    if not loads:
        return False, "unparsable (no LOAD segments)"
    if relro is None:
        return True, "no GNU_RELRO"
    end = relro[0] + relro[1]
    if end % 0x4000 == 0:
        return True, f"RELRO end 0x{end:x} 16 KB-aligned"
    for va, ms in loads:
        if va <= relro[0] < va + ms and va + ms == end:
            return True, f"RELRO end 0x{end:x} == LOAD end"
    return False, f"RELRO end 0x{end:x} (mod 0x4000 = 0x{end % 0x4000:x}) shares a page with writable data"

apks = sys.argv[1:] or sorted(glob.glob("app/build/outputs/apk/*/*/*.apk"))
fail = 0
for apk in apks:
    print(f"== {apk}")
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z:
        for n in sorted(x for x in z.namelist() if x.startswith("lib/") and x.endswith(".so")):
            abi = n.split("/")[1]
            p = z.extract(n, tmp)
            ok, why = check(p)
            if ok: print(f"ok  : {abi}/{Path(n).name}: {why}")
            elif abi in ("arm64-v8a", "x86_64"): print(f"FAIL: {abi}/{Path(n).name}: {why}"); fail = 1
            else: print(f"info: {abi}/{Path(n).name}: {why} (32-bit, not required)")
print("RELRO 16 KB check passed for 64-bit ABIs" if not fail else "RELRO 16 KB check FAILED")
sys.exit(fail)
