#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copy the sha256-pinned candidate voice (model.ort) into
# tts/src/main/assets/voice/candidate/. Does not commit the 64 MB file.
#
# Usage:
#   scripts/sync-voice-model.sh [source-dir]
#
# Source is the first that exists of:
#   $1, $VOICE_MODEL_DIR, a well-known local path, then $VOICE_MODEL_URL or
#   the URL in scripts/voice-model-pin.env (curl).
#
# Exit 0: model installed and verified, already present, or optionally missing
#         (VOICE_MODEL_REQUIRED is unset/0 and the URL 404s / is absent).
# Exit 1: sha256 mismatch or a required fetch failed.
# Exit 2: missing committed manifest/sidecars.
#
# Set VOICE_MODEL_REQUIRED=1 to fail closed when the model cannot be fetched
# (use this for F-Droid submission once the public release exists).
set -euo pipefail
cd "$(dirname "$0")/.."
DEST=tts/src/main/assets/voice/candidate
MANIFEST="$DEST/manifest.json"
PIN=scripts/voice-model-pin.env
[ -f "$MANIFEST" ] || { echo "sync-voice-model: missing $MANIFEST" >&2; exit 2; }

want_model=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["model_sha256"])' "$MANIFEST")
want_tokens=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["tokens_sha256"])' "$MANIFEST")
want_clusters=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["clusters_sha256"])' "$MANIFEST")

if [ -f "$PIN" ]; then
  pin_url=$(grep -E '^VOICE_MODEL_URL=' "$PIN" | cut -d= -f2-)
  pin_sha=$(grep -E '^VOICE_MODEL_SHA256=' "$PIN" | cut -d= -f2-)
  if [ -n "$pin_sha" ] && [ "$pin_sha" != "$want_model" ]; then
    echo "sync-voice-model: voice-model-pin.env sha $pin_sha != manifest $want_model" >&2
    exit 1
  fi
else
  pin_url=
fi
FETCH_URL=${VOICE_MODEL_URL:-$pin_url}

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

# Already installed and verified: nothing to do.
if [ -f "$DEST/model.ort" ] && [ "$(sha "$DEST/model.ort")" = "$want_model" ]; then
  echo "sync-voice-model: already present -> $DEST/model.ort"
  exit 0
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

skip_optional() {
  local reason=$1
  if [ "${VOICE_MODEL_REQUIRED:-0}" = 1 ]; then
    echo "sync-voice-model: required fetch failed ($reason)" >&2
    exit 1
  fi
  echo "sync-voice-model: $reason. Packaging without model.ort; the candidate engine will be unavailable."
  exit 0
}

if [ -z "${SRC:-}" ] || [ ! -f "${SRC:-}/model.ort" ]; then
  if [ -z "${FETCH_URL:-}" ]; then
    skip_optional "no local model.ort and no VOICE_MODEL_URL"
  fi
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  echo "sync-voice-model: fetching $FETCH_URL"
  set +e
  code=$(curl -sS -L --retry 2 --retry-delay 1 -o "$tmp/model.ort" -w '%{http_code}' "$FETCH_URL" 2>"$tmp/curl.err")
  curl_rc=$?
  set -e
  if [ "$curl_rc" -ne 0 ] || [ "$code" != 200 ] || [ ! -s "$tmp/model.ort" ]; then
    err=$(tr '\n' ' ' < "$tmp/curl.err" 2>/dev/null || true)
    skip_optional "fetch of pinned URL returned HTTP ${code:-000} (curl $curl_rc) ${err}"
  fi
  SRC=$tmp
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
