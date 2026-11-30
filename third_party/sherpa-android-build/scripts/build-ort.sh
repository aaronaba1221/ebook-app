#!/usr/bin/env bash
# ONNX Runtime from source for one Android ABI (or 'host' for desktop Linux, used only for RTF comparison).
# Usage: build-ort.sh <arm64-v8a|x86_64|host> [minimal|full]
set -euo pipefail
source "$(dirname "$0")/common.sh"
ABI=$1; VARIANT=${2:-minimal}
BDIR=$WORK/ort-$ABI-$VARIANT
rm -rf "$BDIR"   # always from clean
PROTOC=$("$ROOT/scripts/build-protoc-host.sh")
CF=$(repro_cflags "$BDIR")
args=(--build_dir "$BDIR" --config Release --update --build --parallel "$JOBS"
      --build_shared_lib --skip_tests --skip_submodule_sync --cmake_generator Ninja
      --path_to_protoc_exe "$PROTOC" --cmake_deps_mirror_dir "$ROOT/mirror"
      --compile_no_warning_as_error --disable_ml_ops --allow_running_as_root)
if [ "$VARIANT" = minimal ]; then
  # basic minimal build: ORT-format models only, RTTI off automatically; reduced ops + types from our models
  args+=(--minimal_build --include_ops_by_config "$ROOT/config/required_operators_and_types.config"
         --enable_reduced_operator_type_support)
fi
if [ "$ABI" != host ]; then
  args+=(--android --android_abi "$ABI" --android_api "$ANDROID_API" --android_sdk_path "$ANDROID_SDK" --android_ndk_path "$ANDROID_NDK")
fi
args+=(--cmake_extra_defines onnxruntime_BUILD_UNIT_TESTS=OFF "CMAKE_C_FLAGS=$CF" "CMAKE_CXX_FLAGS=$CF"
       "CMAKE_SHARED_LINKER_FLAGS=$REPRO_LDFLAGS" FETCHCONTENT_FULLY_DISCONNECTED=OFF \
       CMAKE_DISABLE_FIND_PACKAGE_Git=TRUE)  # repro: ORT embeds `git log`/branch of whatever repo encloses the
       # source (cmake/CMakeLists.txt "ORT Build Info"); our tarball has no .git, so it picked up THIS repo's HEAD.
log "ORT $ABI $VARIANT -> $BDIR"
start=$(date +%s)
# Prefer unshare -rn so a missing mirror cannot silently download. Fall back
# when the host cannot create a user namespace (see run_without_network).
run_without_network python3 "$ORT_SRC/tools/ci_build/build.py" "${args[@]}"
end=$(date +%s); log "ORT $ABI $VARIANT done in $((end-start)) s"
echo "$((end-start))" > "$BDIR/BUILD_SECONDS"
