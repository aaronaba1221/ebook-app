#!/usr/bin/env bash
# Fetch every source input (no binaries), verify hashes. Only step that needs network.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd); source "$ROOT/config/versions.env"
SRC=$ROOT/src; DIST=$ROOT/distfiles; MIRROR=$ROOT/mirror
mkdir -p "$SRC" "$DIST" "$MIRROR"

# 1. sherpa-onnx
# SHERPA_SRC may already point at an F-Droid srclib or a pre-unpacked tree (not necessarily $SRC/sherpa-onnx).
if [ -n "${SHERPA_SRC:-}" ] && { [ -e "$SHERPA_SRC/CMakeLists.txt" ] || [ -e "$SHERPA_SRC/sherpa-onnx/CMakeLists.txt" ] || [ -d "$SHERPA_SRC/cmake" ]; }; then
  if [ -d "$SHERPA_SRC/.git" ]; then
    got=$(git -C "$SHERPA_SRC" rev-parse HEAD)
    [ "$got" = "$SHERPA_COMMIT" ] || { echo "sherpa commit mismatch: $got (in SHERPA_SRC=$SHERPA_SRC)"; exit 1; }
  fi
  echo "using existing SHERPA_SRC=$SHERPA_SRC"
else
  if [ ! -d "$SRC/sherpa-onnx/.git" ]; then
    git clone --depth 1 --branch "$SHERPA_TAG" "$SHERPA_URL" "$SRC/sherpa-onnx"
  fi
  got=$(git -C "$SRC/sherpa-onnx" rev-parse HEAD)
  [ "$got" = "$SHERPA_COMMIT" ] || { echo "sherpa commit mismatch: $got"; exit 1; }
  SHERPA_SRC=$SRC/sherpa-onnx
fi

# 2. ONNX Runtime source
if [ -n "${ORT_SRC:-}" ] && [ -e "$ORT_SRC/cmake/deps.txt" ]; then
  echo "using existing ORT_SRC=$ORT_SRC"
else
  if [ ! -f "$DIST/$ORT_TARBALL" ]; then
    for u in $ORT_URLS; do curl -fL --retry 3 -o "$DIST/$ORT_TARBALL.part" "$u" && mv "$DIST/$ORT_TARBALL.part" "$DIST/$ORT_TARBALL" && break || true; done
  fi
  echo "$ORT_SHA512  $DIST/$ORT_TARBALL" | sha512sum -c -
  if [ ! -d "$SRC/onnxruntime-$ORT_VERSION" ]; then tar -C "$SRC" -xzf "$DIST/$ORT_TARBALL"; fi
  ORT_SRC=$SRC/onnxruntime-$ORT_VERSION
fi

# 3. ORT cmake deps -> local mirror (layout = URL without https://).
# URLs come from ORT cmake/deps.txt; integrity is our sha256 pin (config/ort-deps.sha256),
# not the SHA1 field in deps.txt.
NEEDED="abseil_cpp date eigen flatbuffers json microsoft_gsl mp11 onnx protobuf pytorch_cpuinfo re2 safeint kleidiai"
ORT_DEP_PINS="$ROOT/config/ort-deps.sha256"
[ -f "$ORT_DEP_PINS" ] || { echo "missing $ORT_DEP_PINS"; exit 1; }
while IFS=';' read -r name url sha1; do
  [[ "$name" =~ ^#|^$ ]] && continue
  [[ " $NEEDED " == *" $name "* ]] || continue
  pin=$(awk -v n="$name" '$1==n {print $2, $3; found=1} END{exit !found}' "$ORT_DEP_PINS") || {
    echo "no sha256 pin for ort-dep $name in $ORT_DEP_PINS"; exit 1
  }
  pin_sha=${pin%% *}
  pin_url=${pin#* }
  [ "$pin_url" = "$url" ] || { echo "URL mismatch for $name: deps.txt has $url, pin has $pin_url"; exit 1; }
  dst="$MIRROR/${url#https://}"
  if [ ! -f "$dst" ]; then mkdir -p "$(dirname "$dst")"; curl -fsSL --retry 3 -o "$dst" "$url"; fi
  echo "$pin_sha  $dst" | sha256sum -c - >/dev/null || { echo "SHA256 mismatch $name"; exit 1; }
  echo "ok ort-dep $name"
done < "$ORT_SRC/cmake/deps.txt"
# Every pin must have been requested (catches a stale pin file or a typo in NEEDED).
while read -r pname phash purl; do
  [[ "$pname" =~ ^#|^$ ]] && continue
  [[ " $NEEDED " == *" $pname "* ]] || { echo "ort-deps.sha256 has unused/unknown $pname"; exit 1; }
done < "$ORT_DEP_PINS"

# 4. sherpa-onnx cmake deps (source tarballs, SHA256 pinned in sherpa's cmake/*.cmake).
#    Placed in the sherpa source dir, which each cmake/<dep>.cmake checks before downloading.
for f in websocketpp asio kaldi-native-fbank kaldi-native-io kissfft openfst utf8proc kaldifst kaldi-decoder kaldi-hmm-gmm simple-sentencepiece json eigen hclust-cpp; do
  cm="$SHERPA_SRC/cmake/$f.cmake"
  url=$(grep -m1 -oE 'set\([A-Za-z0-9_-]+_URL +"[^"]+"' "$cm" | sed -E 's/.*"(.*)"/\1/')
  hash=$(grep -m1 -oE 'SHA256=[0-9a-f]+' "$cm" | cut -d= -f2)
  # local file name sherpa looks for: first possible_file_locations entry under CMAKE_SOURCE_DIR
  lname=$(grep -m1 -oE '\$\{CMAKE_SOURCE_DIR\}/[^ )]+' "$cm" | sed 's#${CMAKE_SOURCE_DIR}/##')
  dst="$SHERPA_SRC/$lname"
  [ -f "$dst" ] || curl -fsSL --retry 3 -o "$dst" "$url"
  echo "$hash  $dst" | sha256sum -c - >/dev/null || { echo "SHA256 mismatch $f"; exit 1; }
  echo "ok sherpa-dep $f -> $lname"
done
echo "fetch-sources: all inputs verified"
