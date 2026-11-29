#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""L-G04 check (Gauge, 2026-11-29): the GPLv3 section 7 permission is word-for-word identical in LICENSE, NOTICE and
ocr/docs/GPL_EXCEPTION.md, and (optionally) every given APK ships assets/LICENSE byte-identical to LICENSE.
The in-app play notice is extracted from the packaged LICENSE at runtime (LicenseAssets.section7Permission), so an
identical assets/LICENSE implies an identical in-app text.

Usage: check-l-g04.py LICENSE NOTICE GPL_EXCEPTION.md [app.apk ...]     Exit 0 ok, 1 mismatch.
Proposed for CI after the release builds (Jojo/Gauge), e.g.
  python3 qa-tools/check-l-g04.py LICENSE NOTICE ocr/docs/GPL_EXCEPTION.md ci-out/apk/*.apk
"""
import re
import sys
import zipfile

HEAD = "Additional permission under GNU GPL version 3 section 7"
TAIL = "may not distribute builds of your version that include the Google ML Kit Libraries."


def block(text):
    text = re.sub(r"^\s*>\s?", "", text, flags=re.M)  # Markdown quote markers
    norm = " ".join(text.split())
    i = norm.find(HEAD)
    j = norm.find(TAIL, i)
    if i < 0 or j < 0:
        return None
    return norm[i:j + len(TAIL)]


if len(sys.argv) < 4:
    sys.exit(__doc__)
lic_path, notice_path, exc_path, *apks = sys.argv[1:]
lic_raw = open(lic_path, "rb").read()
ref = block(open(exc_path, encoding="utf-8").read())
rc = 0
for name, path in (("LICENSE", lic_path), ("NOTICE", notice_path)):
    b = block(open(path, encoding="utf-8").read())
    ok = b is not None and b == ref
    print(f"{name}: section 7 text {'identical to' if ok else 'DIFFERS from / missing vs'} {exc_path}"
          + (f" ({len(b.split())} words)" if b else ""))
    rc |= 0 if ok else 1
for apk in apks:
    with zipfile.ZipFile(apk) as z:
        try:
            data = z.read("assets/LICENSE")
        except KeyError:
            print(f"{apk}: assets/LICENSE MISSING"); rc = 1; continue
    ok = data == lic_raw
    print(f"{apk}: assets/LICENSE {'byte-identical to' if ok else 'DIFFERS from'} {lic_path}"); rc |= 0 if ok else 1
print("check-l-g04:", "FAIL" if rc else "ok")
sys.exit(rc)
