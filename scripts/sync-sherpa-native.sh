#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copy sha256-verified sherpa-onnx / ORT JNI libs into :tts:sherpa-native generated jniLibs
# (or a destination you pass). Does not commit binaries.
# Usage: scripts/sync-sherpa-native.sh [artifacts/minimal] [dest-jniLibs]
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=${1:-${SHERPA_ANDROID_BUILD:+$SHERPA_ANDROID_BUILD/artifacts/minimal}}
if [ -z "${SRC:-}" ]; then
  for c in third_party/sherpa-android-build/artifacts/minimal \
           /workspace/voice-training/echo/sherpa-android-build/artifacts/minimal; do
    if [ -f "$c/jniLibs/arm64-v8a/libsherpa-onnx-jni.so" ]; then SRC=$c; break; fi
  done
fi
[ -n "${SRC:-}" ] || { echo "artifacts/minimal not found; run third_party/sherpa-android-build/build.sh first" >&2; exit 1; }
DEST=${2:-tts/sherpa-native/build/sherpa-native/jniLibs}
SHAS=tts/sherpa-native/expected-shas.txt
mkdir -p "$DEST"
fail=0
while read -r rel want; do
  [ -z "${rel:-}" ] || [ "${rel:0:1}" = "#" ] && continue
  f="$SRC/jniLibs/$rel"
  if [ ! -f "$f" ]; then echo "MISSING $f"; fail=1; continue; fi
  got=$(sha256sum "$f" | awk '{print $1}')
  if [ "$got" != "$want" ]; then echo "SHA MISMATCH $rel expected $want got $got"; fail=1; continue; fi
  mkdir -p "$DEST/$(dirname "$rel")"
  cp -a "$f" "$DEST/$rel"
  echo "ok  $rel  $got"
done < <(grep -v '^#' "$SHAS" | grep -v '^$')
[ $fail -eq 0 ] || exit 1
echo "sync-sherpa-native: all shas verified -> $DEST"
