#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""F-Droid gate (Gauge): fail if a SIGNED APK carries APK Signing Block entries that fdroidserver's scanner rejects
(fdroidserver/scanner.py APK_SIGNING_BLOCK_IDS, checked 2026-11-27): 0x504B4453 'Dependency metadata' (AGP
dependenciesInfo, encrypted with a Google key), 0x2146444E Play 'Frosting', 0x71777777 'Meituan payload'.
An unsigned APK has no signing block, so CI signs the free release APK with a throwaway key first (see ci.yml).
Fix in the build: android { dependenciesInfo { includeInApk = false } } (keep includeInBundle for the Play AAB).
Usage: scripts/check-signing-blocks.py app-free-release-signed.apk
"""
import struct, sys

BAD = {0x504B4453: "Dependency metadata (AGP dependenciesInfo)", 0x2146444E: "Google Play Frosting", 0x71777777: "Meituan payload"}
KNOWN = {0x7109871A: "v2 signature", 0xF05368C0: "v3 signature", 0x1B93AD61: "v3.1 signature", 0x42726577: "verity padding", 0x6DFF800D: "source stamp v2"}

def blocks(path):
    data = open(path, "rb").read()
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        raise SystemExit(f"{path}: not a zip")
    cd_off = struct.unpack_from("<I", data, eocd + 16)[0]
    if data[cd_off - 16:cd_off] != b"APK Sig Block 42":
        return None
    size = struct.unpack_from("<Q", data, cd_off - 24)[0]
    start = cd_off - size - 8
    pos, end, out = start + 8, cd_off - 24, []
    while pos < end:
        ln = struct.unpack_from("<Q", data, pos)[0]
        bid = struct.unpack_from("<I", data, pos + 8)[0]
        out.append((bid, ln - 4))
        pos += 8 + ln
    return out

rc = 0
for apk in sys.argv[1:] or sys.exit(__doc__):
    b = blocks(apk)
    if b is None:
        print(f"{apk}: UNSIGNED (no APK Signing Block) - sign it first, the check would be meaningless"); rc = 2; continue
    for bid, ln in b:
        name = BAD.get(bid) or KNOWN.get(bid) or "unknown"
        print(f"{apk}: block 0x{bid:08X} {name} ({ln} bytes)")
        if bid in BAD:
            rc = max(rc, 1)
    print(f"{apk}: {'FAIL' if rc == 1 else 'ok'}")
sys.exit(rc)
