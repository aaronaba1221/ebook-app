#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# 16 KB page-size check for built APKs: (1) every lib/**/*.so is stored uncompressed at a 16 KB-aligned offset
# (zipalign -P 16), (2) every 64-bit .so has ELF LOAD segments aligned to >= 16 KB (2**14). 32-bit ABIs are reported only
# (Play's 16 KB requirement applies to 64-bit devices).
# Usage: scripts/check-16kb.sh [apk ...]   (default: app/build/outputs/apk/*/*/*.apk)
set -uo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_SDK_ROOT:-/workspace/android-sdk}"
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
READELF=$(ls "$SDK"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf | sort -V | tail -1)
apks=("$@"); [[ ${#apks[@]} -eq 0 ]] && apks=(app/build/outputs/apk/*/*/*.apk)
fail=0
for apk in "${apks[@]}"; do
  echo "== $apk"
  if "$BT/zipalign" -c -P 16 -v 4 "$apk" | grep -E "lib/.*\.so" | grep -v "(OK" ; then echo "FAIL: zip alignment"; fail=1; else echo "ok  zip: all .so 16 KB-aligned and stored"; fi
  tmp=$(mktemp -d); unzip -q -o "$apk" 'lib/*' -d "$tmp" 2>/dev/null || true
  for so in "$tmp"/lib/*/*.so; do
    [[ -f "$so" ]] || continue
    abi=$(basename "$(dirname "$so")")
    min=$("$READELF" -lW "$so" | awk '$1=="LOAD"{print $NF}' | sort -u | head -1)
    bad=$("$READELF" -lW "$so" | awk '$1=="LOAD"{print $NF}' | while read -r a; do (( a < 0x4000 )) && echo "$a"; done | head -1)
    if [[ -n "$bad" ]]; then
      if [[ "$abi" == arm64-v8a || "$abi" == x86_64 ]]; then echo "FAIL: $abi/$(basename "$so") LOAD align $bad"; fail=1
      else echo "info: $abi/$(basename "$so") LOAD align $bad (32-bit, not required)"; fi
    fi
  done
  rm -rf "$tmp"
done
[[ $fail == 0 ]] && echo "16 KB check passed for 64-bit ABIs"
exit $fail
