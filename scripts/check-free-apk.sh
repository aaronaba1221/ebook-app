#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Second F-Droid gate (after ./gradlew checkFreeClasspath): scan the built free APK itself for Google SDK classes and
# PDFium natives. Fails on Lcom/google/android/gms, Lcom/google/firebase, Lcom/google/mlkit,
# Lcom/google/android/datatransport, Lcom/google/android/odml, Lio/legere, or lib*pdfium*.so / lib*mlkit*.so.
# Usage: scripts/check-free-apk.sh [apk]   (default: app/build/outputs/apk/free/debug/app-free-debug.apk)
set -uo pipefail
cd "$(dirname "$0")/.." || exit 2
SDK="${ANDROID_SDK_ROOT:-/workspace/android-sdk}"
BT=$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
apk="${1:-app/build/outputs/apk/free/debug/app-free-debug.apk}"
[[ -f "$apk" ]] || { echo "no APK at $apk (build assembleFreeDebug first)"; exit 2; }
fail=0
tmp=$(mktemp -d); unzip -q -o "$apk" 'classes*.dex' 'lib/*' -d "$tmp" 2>/dev/null || true
hits=$(for d in "$tmp"/classes*.dex; do "$BT/dexdump" "$d" 2>/dev/null | grep -oE "Class descriptor *: 'L(com/google/android/gms|com/google/firebase|com/google/mlkit|com/google/android/datatransport|com/google/android/odml|io/legere)/[^']*" ; done | sort -u)
if [[ -n "$hits" ]]; then echo "FAIL: forbidden classes in $apk:"; echo "$hits" | head -20; echo "($(echo "$hits" | wc -l) total)"; fail=1; else echo "ok  dex: no gms/firebase/mlkit/datatransport/odml/io.legere classes"; fi
so=$(find "$tmp/lib" -iname '*pdfium*' -o -iname '*mlkit*' 2>/dev/null | sed "s|$tmp/||")
if [[ -n "$so" ]]; then echo "FAIL: forbidden native libraries:"; echo "$so"; fail=1; else echo "ok  lib: no pdfium/mlkit natives"; fi
rm -rf "$tmp"
exit $fail
