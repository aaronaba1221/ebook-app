#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copy the sha256-pinned candidate voice (model.ort) into
# tts/src/main/assets/voice/candidate/. Does not commit the 64 MB file.
#
# Usage:
#   VOICE_MODEL=required|none scripts/sync-voice-model.sh
#
# VOICE_MODEL has no default. The script exits 2 if it is unset or is not
# exactly required or none. Local path arguments are not accepted; the only
# sources are the pinned URL in scripts/voice-model-pin.env
# (VOICE_MODEL_URL overrides) or, when GH_TOKEN or GITHUB_TOKEN is set and
# the URL is a github.com release asset, the GitHub API
# (/repos/{owner}/{repo}/releases/assets/{id}) with
# Accept: application/octet-stream. Tokens are never printed.
#
# required: install and sha256-verify model.ort, or exit 1.
# none: do not fetch; exit 1 if DEST/model.ort is already present.
#
# Exit 0: required model installed and verified, or none and the file is absent.
# Exit 1: sha256 mismatch, a required fetch failed, or none but the file is present.
# Exit 2: missing committed manifest/sidecars, or VOICE_MODEL is unset/invalid.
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


if [ $# -gt 0 ]; then
  echo "sync-voice-model: local source arguments are not accepted; sources are the pinned URL or authenticated API" >&2
  exit 2
fi
case "${VOICE_MODEL:-}" in
  required|none) ;;
  "")
    echo "sync-voice-model: set VOICE_MODEL=required or VOICE_MODEL=none (no default)" >&2
    exit 2
    ;;
  *)
    echo "sync-voice-model: VOICE_MODEL must be required or none, not '${VOICE_MODEL}'" >&2
    exit 2
    ;;
esac

# Always check the committed sidecars.
got_tokens=$(sha "$DEST/tokens.txt")
got_clusters=$(sha "$DEST/clusters.json")
if [ "$got_tokens" != "$want_tokens" ] || [ "$got_clusters" != "$want_clusters" ]; then
  echo "sync-voice-model: committed tokens/clusters do not match manifest.json" >&2
  echo "  tokens   $got_tokens (want $want_tokens)" >&2
  echo "  clusters $got_clusters (want $want_clusters)" >&2
  exit 1
fi

if [ "$VOICE_MODEL" = none ]; then
  if [ -f "$DEST/model.ort" ]; then
    echo "sync-voice-model: VOICE_MODEL=none but $DEST/model.ort is present; refusing to package a local copy" >&2
    exit 1
  fi
  echo "sync-voice-model: VOICE_MODEL=none; packaging without model.ort"
  exit 0
fi

# required
if [ -f "$DEST/model.ort" ]; then
  got=$(sha "$DEST/model.ort")
  if [ "$got" = "$want_model" ]; then
    echo "sync-voice-model: already present -> $DEST/model.ort sha256 $got"
    exit 0
  fi
  echo "sync-voice-model: existing $DEST/model.ort sha256 $got != $want_model; removing and refetching" >&2
  rm -f "$DEST/model.ort"
fi

# Write curl headers to $1 (mode 0600). Accept value is $2.
# Reads GH_TOKEN or GITHUB_TOKEN from the environment; never prints them.
write_curl_headers() {
  python3 - "$1" "$2" <<'PY'
import os, sys
path, accept = sys.argv[1], sys.argv[2]
token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or ""
flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC
fd = os.open(path, flags, 0o600)
with os.fdopen(fd, "w") as f:
    if token:
        f.write("Authorization: Bearer %s\n" % token)
    f.write("Accept: %s\n" % accept)
    f.write("X-GitHub-Api-Version: 2022-11-28\n")
PY
}

redact_err() {
  python3 - "$1" <<'PY'
import os, sys
text = open(sys.argv[1], errors="replace").read()
for key in ("GH_TOKEN", "GITHUB_TOKEN"):
    tok = os.environ.get(key) or ""
    if tok:
        text = text.replace(tok, "***")
print(" ".join(text.split()))
PY
}

header_location() {
  python3 - "$1" <<'PY'
import sys
loc = ""
for raw in open(sys.argv[1], "rb"):
    if raw.lower().startswith(b"location:"):
        loc = raw.split(b":", 1)[1].strip().decode("utf-8", "replace")
print(loc)
PY
}

# Parse github.com/<owner>/<repo>/releases/download/<tag>/<name>
parse_github_release_url() {
  python3 - "$1" <<'PY'
import re, sys
m = re.match(
    r"^https://github.com/([^/]+)/([^/]+)/releases/download/([^/]+)/([^/?#]+)$",
    sys.argv[1] or "",
)
if m:
    print("\t".join(m.groups()))
PY
}

# Fetch $name from a private or public GitHub release via the API. Prints
# HTTP code on stdout as the last line is not used; sets FETCH_HTTP_CODE and
# writes the file to $1. Returns 0 only when a non-empty file was written.
fetch_github_release_asset() {
  local out=$1 owner=$2 repo=$3 tag=$4 name=$5
  local api="https://api.github.com/repos/${owner}/${repo}/releases/tags/${tag}"
  echo "sync-voice-model: fetching ${name} via GitHub API from ${owner}/${repo} tag ${tag}"
  write_curl_headers "$tmp/hdr-json" "application/vnd.github+json"
  set +e
  FETCH_HTTP_CODE=$(curl -sS --retry 2 --retry-delay 1 \
    -D "$tmp/rel.hdr" -o "$tmp/rel.json" -w '%{http_code}' \
    -H "@$tmp/hdr-json" "$api" 2>"$tmp/curl.err")
  local rc=$?
  set -e
  if [ "$rc" -ne 0 ] || [ "$FETCH_HTTP_CODE" != 200 ]; then
    return 1
  fi
  local asset_id
  asset_id=$(python3 - "$tmp/rel.json" "$name" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
name = sys.argv[2]
for asset in data.get("assets") or []:
    if asset.get("name") == name:
        print(asset["id"])
        break
PY
  )
  if [ -z "$asset_id" ]; then
    FETCH_HTTP_CODE=404
    echo "sync-voice-model: release ${tag} has no asset named ${name}" >&2
    return 1
  fi
  local asset_api="https://api.github.com/repos/${owner}/${repo}/releases/assets/${asset_id}"
  write_curl_headers "$tmp/hdr-octet" "application/octet-stream"
  # Do not use curl -L here: following the 302 with the Authorization header
  # to the blob host causes the download to fail. Follow Location without auth.
  set +e
  FETCH_HTTP_CODE=$(curl -sS --retry 2 --retry-delay 1 \
    -D "$tmp/asset.hdr" -o "$tmp/asset.body" -w '%{http_code}' \
    -H "@$tmp/hdr-octet" "$asset_api" 2>"$tmp/curl.err")
  rc=$?
  set -e
  if [ "$rc" -eq 0 ] && [ "$FETCH_HTTP_CODE" = 200 ] && [ -s "$tmp/asset.body" ]; then
    mv "$tmp/asset.body" "$out"
    return 0
  fi
  if [ "$rc" -eq 0 ] && [ "$FETCH_HTTP_CODE" = 302 -o "$FETCH_HTTP_CODE" = 301 -o "$FETCH_HTTP_CODE" = 303 -o "$FETCH_HTTP_CODE" = 307 -o "$FETCH_HTTP_CODE" = 308 ]; then
    local loc
    loc=$(header_location "$tmp/asset.hdr")
    if [ -z "$loc" ]; then
      return 1
    fi
    set +e
    FETCH_HTTP_CODE=$(curl -sS -L --retry 2 --retry-delay 1 \
      -o "$out" -w '%{http_code}' "$loc" 2>"$tmp/curl.err")
    rc=$?
    set -e
    if [ "$rc" -eq 0 ] && [ "$FETCH_HTTP_CODE" = 200 ] && [ -s "$out" ]; then
      return 0
    fi
  fi
  return 1
}

if [ -z "${FETCH_URL:-}" ]; then
  echo "sync-voice-model: VOICE_MODEL=required but no VOICE_MODEL_URL is pinned" >&2
  exit 1
fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
release_parts=$(parse_github_release_url "$FETCH_URL" || true)
FETCH_HTTP_CODE=
if { [ -n "${GH_TOKEN:-}" ] || [ -n "${GITHUB_TOKEN:-}" ]; } && [ -n "$release_parts" ]; then
  IFS=$'\t' read -r gh_owner gh_repo gh_tag gh_name <<<"$release_parts"
  if fetch_github_release_asset "$tmp/model.ort" "$gh_owner" "$gh_repo" "$gh_tag" "$gh_name"; then
    SRC=$tmp
  else
    err=$(redact_err "$tmp/curl.err" 2>/dev/null || true)
    echo "sync-voice-model: required authenticated fetch of ${gh_name} from ${gh_owner}/${gh_repo} tag ${gh_tag} returned HTTP ${FETCH_HTTP_CODE:-000} ${err}" >&2
    exit 1
  fi
else
  echo "sync-voice-model: fetching $FETCH_URL"
  set +e
  FETCH_HTTP_CODE=$(curl -sS -L --retry 2 --retry-delay 1 -o "$tmp/model.ort" -w '%{http_code}' "$FETCH_URL" 2>"$tmp/curl.err")
  curl_rc=$?
  set -e
  if [ "$curl_rc" -ne 0 ] || [ "$FETCH_HTTP_CODE" != 200 ] || [ ! -s "$tmp/model.ort" ]; then
    err=$(redact_err "$tmp/curl.err" 2>/dev/null || true)
    echo "sync-voice-model: required fetch of pinned URL returned HTTP ${FETCH_HTTP_CODE:-000} (curl $curl_rc) ${err}" >&2
    exit 1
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
echo "sync-voice-model: verified -> $DEST sha256 $got"
