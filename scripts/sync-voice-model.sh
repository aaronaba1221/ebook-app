#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copy the sha256-pinned candidate voice (model.ort) into
# tts/src/main/assets/voice/candidate/. Does not commit the 64 MB file.
#
# Usage:
#   scripts/sync-voice-model.sh [source-dir]
#
# Source is the first that exists of:
#   $1, $VOICE_MODEL_DIR, $VOICE_MODEL_URL (curl), or a well-known local path.
# Destination files tokens.txt and clusters.json are verified against the
# committed copies. model.ort is verified against manifest.json.
set -euo pipefail
cd "$(dirname "$0")/.."
DEST=tts/src/main/assets/voice/candidate
MANIFEST="$DEST/manifest.json"
[ -f "$MANIFEST" ] || { echo "sync-voice-model: missing $MANIFEST" >&2; exit 2; }

want_model=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["model_sha256"])' "$MANIFEST")
want_tokens=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["tokens_sha256"])' "$MANIFEST")
want_clusters=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["clusters_sha256"])' "$MANIFEST")

sha() { sha256sum "$1" | awk '{print $1}'; }

# Always check the committed sidecars.
got_tokens=$(sha "$DEST/tokens.txt")
got_clusters=$(sha "$DEST/clusters.json")
if [ "$got_tokens" != "$want_tokens" ] || [ "$got_clusters" != "$want_clusters" ]; then
  echo "sync-voice-model: committed tokens/clusters do not match manifest.json" >&2
  echo "  tokens   $got_tokens (want $want_tokens)" >&2
  echo "  clusters $got_clusters (want $want_clusters)" >&2
  exit 1
fi

SRC=${1:-${VOICE_MODEL_DIR:-}}
if [ -z "$SRC" ]; then
  for c in \
    /workspace/voice-training/echo/piper-finetune/run-5090/release/sherpa \
    "$HOME/voice-models/run-5090/sherpa"
  do
    if [ -f "$c/model.ort" ]; then SRC=$c; break; fi
  done
fi

if [ -n "${VOICE_MODEL_URL:-}" ] && { [ -z "${SRC:-}" ] || [ ! -f "${SRC:-}/model.ort" ]; }; then
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  echo "sync-voice-model: fetching \$VOICE_MODEL_URL"
  curl -fsSL "$VOICE_MODEL_URL" -o "$tmp/model.ort"
  SRC=$tmp
fi

if [ -z "${SRC:-}" ] || [ ! -f "$SRC/model.ort" ]; then
  echo "sync-voice-model: model.ort not found." >&2
  echo "Set VOICE_MODEL_DIR to a directory containing model.ort, or VOICE_MODEL_URL to a" >&2
  echo "sha256-pinned download (F-Droid prebuild). Unit tests do not need the file." >&2
  exit 3
fi

got=$(sha "$SRC/model.ort")
if [ "$got" != "$want_model" ]; then
  echo "sync-voice-model: SHA MISMATCH model.ort expected $want_model got $got" >&2
  exit 1
fi
cp -a "$SRC/model.ort" "$DEST/model.ort"
echo "ok  model.ort  $got  -> $DEST/model.ort"

# If the source also has the sidecars, confirm they match what we already committed.
for f in tokens.txt clusters.json; do
  if [ -f "$SRC/$f" ]; then
    got=$(sha "$SRC/$f")
    want=$( [ "$f" = tokens.txt ] && echo "$want_tokens" || echo "$want_clusters" )
    if [ "$got" != "$want" ]; then
      echo "sync-voice-model: source $f sha $got does not match committed $want" >&2
      exit 1
    fi
  fi
done
echo "sync-voice-model: verified -> $DEST"
