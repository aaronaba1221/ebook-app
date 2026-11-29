#!/usr/bin/env bash
# Strip, copy to artifacts/<name>/jniLibs/<abi>/, and check 16 KB LOAD alignment + no build-id.
# Usage: collect.sh <abi> [variant] [artifact-name]
set -euo pipefail
source "$(dirname "$0")/common.sh"
ABI=$1; VARIANT=${2:-minimal}; NAME=${3:-$VARIANT}
case $ABI in arm64-v8a) bname=build-android-arm64-v8a;; x86_64) bname=build-android-x86-64;; esac
STRIP=$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip
READELF=$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf
D=$ROOT/artifacts/$NAME/jniLibs/$ABI; rm -rf "$D"; mkdir -p "$D"
"$STRIP" --strip-unneeded -o "$D/libonnxruntime.so" "$WORK/ort-$ABI-$VARIANT/Release/libonnxruntime.so"
"$STRIP" --strip-unneeded -o "$D/libsherpa-onnx-jni.so" "$WORK/sherpa-$ABI-$VARIANT/$bname/install/lib/libsherpa-onnx-jni.so"
ok=1
for so in "$D"/*.so; do
  aligns=$("$READELF" -lW "$so" | awk '$1=="LOAD"{print $NF}' | sort -u | tr '\n' ' ')
  bid=$("$READELF" -nW "$so" | grep -c "GNU_BUILD_ID" || true)
  printf '%-24s %10s bytes  LOAD align: %s build-id notes: %s\n' "$(basename "$so")" "$(stat -c %s "$so")" "$aligns" "$bid"
  [ "$aligns" = "0x4000 " ] || ok=0
done
(cd "$D" && sha256sum *.so)
[ $ok = 1 ] && echo "ALIGNMENT OK (all LOAD segments 0x4000)" || { echo "ALIGNMENT FAIL"; exit 1; }
