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
# Host tools: protoc is built with g++, ORT build.py uses Ninja, and
# --include_ops_by_config imports parse_config (needs the Python flatbuffers module).
# GitHub-hosted runners and the F-Droid buildserver image do not always have these.
for cmd in g++ ninja python3; do
  command -v "$cmd" >/dev/null || { echo "missing host tool: $cmd (install g++, ninja-build, python3-flatbuffers)" >&2; exit 1; }
done
if ! python3 -c 'import flatbuffers' 2>/dev/null; then
  echo "Python module flatbuffers is not installed. ORT build.py --include_ops_by_config imports parse_config from it." >&2
  echo "Install python3-flatbuffers (Debian/Ubuntu) or pip install flatbuffers." >&2
  exit 1
fi
third_party/sherpa-android-build/build.sh --abi arm64-v8a --abi x86_64
scripts/sync-sherpa-native.sh third_party/sherpa-android-build/artifacts/minimal
