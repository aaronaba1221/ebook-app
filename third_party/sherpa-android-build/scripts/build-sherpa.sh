#!/usr/bin/env bash
# sherpa-onnx v2.0.3 JNI for one ABI, via upstream build-android-<abi>.sh, against OUR from-source ORT.
# Usage: build-sherpa.sh <arm64-v8a|x86_64> [ort-variant=minimal]
set -euo pipefail
source "$(dirname "$0")/common.sh"
ABI=$1; VARIANT=${2:-minimal}
case $ABI in arm64-v8a) script=build-android-arm64-v8a.sh; bname=build-android-arm64-v8a;;
             x86_64) script=build-android-x86-64.sh; bname=build-android-x86-64;; esac
ORT_B=$WORK/ort-$ABI-$VARIANT/Release
[ -f "$ORT_B/libonnxruntime.so" ] || { echo "build ORT first: $ORT_B"; exit 1; }
S=$WORK/sherpa-$ABI-$VARIANT
rm -rf "$S"; mkdir -p "$S"
# Private copy of the pinned source (+ verified dep tarballs that sherpa's cmake/<dep>.cmake look for in
# CMAKE_SOURCE_DIR), so the build dir is fresh and the upstream checkout stays clean.
(cd "$SHERPA_SRC" && tar --exclude=.git -cf - .) | (cd "$S" && tar -xf -)
bash "$ROOT/patches/0001-sherpa-build-android-jobs.patch.sh" < "$S/$script" > "$S/$script.local"
# Headers + lib of our ORT build. Upstream's script then skips its download of prebuilt ORT
# ("Using externally provided ONNX Runtime").
mkdir -p "$S/_ort/lib"
cp "$ORT_B/libonnxruntime.so" "$S/_ort/lib/"
export SHERPA_ONNXRUNTIME_LIB_DIR=$S/_ort/lib
export SHERPA_ONNXRUNTIME_INCLUDE_DIR=$ORT_SRC/include/onnxruntime/core/session
export SHERPA_ONNX_ENABLE_JNI=ON SHERPA_ONNX_ENABLE_C_API=OFF SHERPA_ONNX_ENABLE_BINARY=OFF
export SHERPA_ONNX_ENABLE_TTS=ON SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF
export SHERPA_ONNX_ANDROID_PLATFORM=android-$ANDROID_API SHERPA_JOBS=$JOBS
BD=$S/$bname
# CMake seeds CMAKE_<LANG>_FLAGS / CMAKE_SHARED_LINKER_FLAGS from these env vars on first configure.
CF="-ffile-prefix-map=$ROOT=/src -ffile-prefix-map=$ANDROID_NDK=/ndk -ffile-prefix-map=$S=/sherpa -ffile-prefix-map=$BD=/build -no-canonical-prefixes"
export REPRO_CFLAGS="$CF" REPRO_LDFLAGS
log "sherpa $ABI ($VARIANT ORT) in $S"
start=$(date +%s)
(cd "$S" && run_without_network bash "./$script.local") > "$S/build.log" 2>&1 || { tail -40 "$S/build.log"; exit 1; }
end=$(date +%s); log "sherpa $ABI done in $((end-start)) s"; echo $((end-start)) > "$S/BUILD_SECONDS"
grep -q "Using externally provided ONNX Runtime" "$S/build.log" || { echo "ERROR: upstream script did not take our ORT"; exit 1; }
