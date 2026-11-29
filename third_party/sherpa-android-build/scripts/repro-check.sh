#!/usr/bin/env bash
# Reproducibility: build the same ABI from clean in a second, different directory and compare sha256.
# Usage: repro-check.sh <abi> [variant]   (A = artifacts/<variant>, B = built under work-b/)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd); export ROOT
ABI=$1; VARIANT=${2:-minimal}
export WORK=$ROOT/work-b; rm -rf "$WORK/ort-$ABI-$VARIANT" "$WORK/sherpa-$ABI-$VARIANT"; mkdir -p "$WORK"
# reuse the host protoc (a build tool, not shipped)
mkdir -p "$WORK/host-protoc"; cp -n "$ROOT/work/host-protoc/protoc" "$WORK/host-protoc/" || true
"$ROOT/scripts/build-ort.sh" "$ABI" "$VARIANT"
"$ROOT/scripts/build-sherpa.sh" "$ABI" "$VARIANT"
"$ROOT/scripts/collect.sh" "$ABI" "$VARIANT" "$VARIANT-repro-b"
A=$ROOT/artifacts/$VARIANT/jniLibs/$ABI; B=$ROOT/artifacts/$VARIANT-repro-b/jniLibs/$ABI
if diff <(cd "$A" && sha256sum *.so) <(cd "$B" && sha256sum *.so); then echo "REPRO OK $ABI"; else
  echo "REPRO DIFF $ABI"; for f in "$A"/*.so; do cmp -l "$f" "$B/$(basename "$f")" | wc -l | xargs echo "$(basename "$f") differing bytes:"; done; exit 1; fi
