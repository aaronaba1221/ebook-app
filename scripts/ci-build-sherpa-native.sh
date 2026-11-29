#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Build sherpa-onnx + ORT from source (arm64-v8a, x86_64) and verify expected-shas.txt.
# Used by CI, the release/reproducible workflows, and the F-Droid recipe's build: step.
set -euo pipefail
cd "$(dirname "$0")/.."
ANDROID_SDK="${ANDROID_SDK:-${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}}"
if [ -z "${ANDROID_SDK}" ]; then
  echo "ANDROID_SDK / ANDROID_SDK_ROOT / ANDROID_HOME is not set" >&2
  exit 1
fi
export ANDROID_SDK
export JOBS="${JOBS:-2}"
third_party/sherpa-android-build/build.sh --abi arm64-v8a --abi x86_64
scripts/sync-sherpa-native.sh third_party/sherpa-android-build/artifacts/minimal
