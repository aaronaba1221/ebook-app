#!/usr/bin/env bash
# Host protoc 21.12 built from the protobuf source zip in mirror/ (ORT would otherwise DOWNLOAD a prebuilt protoc
# when cross-compiling: cmake/external/onnxruntime_external_deps.cmake, "Download a protoc binary from Internet").
set -euo pipefail
source "$(dirname "$0")/common.sh"
OUT=$WORK/host-protoc; [ -x "$OUT/protoc" ] && { echo "$OUT/protoc"; exit 0; }
zip=$ROOT/mirror/github.com/protocolbuffers/protobuf/archive/refs/tags/v21.12.zip
rm -rf "$OUT"; mkdir -p "$OUT"; cd "$OUT"
python3 -c "import zipfile,sys;zipfile.ZipFile(sys.argv[1]).extractall('.')" "$zip"
cmake -S protobuf-21.12 -B b -G Ninja -DCMAKE_BUILD_TYPE=Release -Dprotobuf_BUILD_TESTS=OFF \
  -Dprotobuf_BUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON >/dev/null
cmake --build b --target protoc -j "$JOBS" >/dev/null
cp b/protoc "$OUT/protoc"; rm -rf b protobuf-21.12; "$OUT/protoc" --version >&2; echo "$OUT/protoc"
