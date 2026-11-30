#!/usr/bin/env bash
# One entry point. Builds ONNX Runtime + sherpa-onnx JNI from source for Android, offline.
#   ./build.sh --abi arm64-v8a            (repeatable: --abi arm64-v8a --abi x86_64; default both)
#   ./build.sh --fetch-only               (download + verify sources/NDK-independent inputs, needs network)
#   options: --variant minimal|full  --work DIR  --jobs N (max 2 on the shared box)
# Output: artifacts/<variant>/jniLibs/<abi>/{libonnxruntime.so,libsherpa-onnx-jni.so}
#         artifacts/<variant>/kotlin/com/k2fsa/sherpa/onnx/*.kt (vendored Kotlin API)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")" && pwd); export ROOT
ABIS=(); VARIANT=minimal; FETCH_ONLY=0
while [ $# -gt 0 ]; do case $1 in
  --abi) ABIS+=("$2"); shift 2;; --variant) VARIANT=$2; shift 2;;
  --work) export WORK=$(mkdir -p "$2" && cd "$2" && pwd); shift 2;;
  --jobs) export JOBS=$2; shift 2;; --fetch-only) FETCH_ONLY=1; shift;;
  *) echo "unknown arg $1"; exit 2;; esac; done
[ ${#ABIS[@]} -gt 0 ] || ABIS=(arm64-v8a x86_64)
source "$ROOT/scripts/common.sh"
[ "${JOBS}" -le 2 ] || { echo "refusing JOBS>2 on the shared box"; exit 2; }
"$ROOT/scripts/fetch-sources.sh"
[ $FETCH_ONLY = 1 ] && exit 0
if [ ! -d "$ANDROID_NDK" ]; then
  echo "NDK $NDK_VERSION missing at $ANDROID_NDK" >&2
  exit 1
fi
if [ ! -f "$ANDROID_NDK/source.properties" ] || ! grep -q "Pkg.Revision = $NDK_VERSION" "$ANDROID_NDK/source.properties"; then
  echo "NDK at $ANDROID_NDK is not revision $NDK_VERSION. source.properties:" >&2
  cat "$ANDROID_NDK/source.properties" >&2 || true
  exit 1
fi
echo "using NDK $NDK_VERSION at $ANDROID_NDK"
avail=$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo)
if ! [ "${avail:-0}" -ge 1500 ]; then
  echo "only ${avail:-unknown} MB RAM available; need >= 1500 for -j2" >&2
  exit 1
fi
for abi in "${ABIS[@]}"; do
  "$ROOT/scripts/build-ort.sh" "$abi" "$VARIANT"
  "$ROOT/scripts/build-sherpa.sh" "$abi" "$VARIANT"
  "$ROOT/scripts/collect.sh" "$abi" "$VARIANT"
done
K=$ROOT/artifacts/$VARIANT/kotlin/com/k2fsa/sherpa/onnx; mkdir -p "$K"
cp "$SHERPA_SRC/sherpa-onnx/kotlin-api/Tts.kt" "$K/"
cp "$SHERPA_SRC/LICENSE" "$ROOT/artifacts/$VARIANT/LICENSE.sherpa-onnx"
cp "$ORT_SRC/LICENSE" "$ROOT/artifacts/$VARIANT/LICENSE.onnxruntime"
cp "$ORT_SRC/ThirdPartyNotices.txt" "$ROOT/artifacts/$VARIANT/ThirdPartyNotices.onnxruntime.txt"
echo "done: $ROOT/artifacts/$VARIANT"
