#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Fetch or verify g2p_en checkpoint20.npz into tts/src/main/assets/voice/g2p/.
# The file is committed (3.3 MB). This script is for a clean rebuild or F-Droid.
set -euo pipefail
cd "$(dirname "$0")/.."
DEST=tts/src/main/assets/voice/g2p
WANT=b8af35e4596d8dd5836dfd3fe9b2ba4f97b9c311efe8879544cbcfcbd566d8c6
mkdir -p "$DEST"
if [ -f "$DEST/checkpoint20.npz" ]; then
  got=$(sha256sum "$DEST/checkpoint20.npz" | awk '{print $1}')
  if [ "$got" = "$WANT" ]; then
    echo "ok  checkpoint20.npz  $got"
    exit 0
  fi
  echo "sync-g2p-en: existing file sha $got != $WANT, refetching" >&2
  rm -f "$DEST/checkpoint20.npz"
fi
# Prefer a local copy, then a pinned URL (override with G2P_EN_URL).
if [ -n "${G2P_EN_SRC:-}" ] && [ -f "$G2P_EN_SRC" ]; then
  cp -a "$G2P_EN_SRC" "$DEST/checkpoint20.npz"
elif [ -n "${G2P_EN_URL:-}" ]; then
  curl -fsSL "$G2P_EN_URL" -o "$DEST/checkpoint20.npz"
else
  echo "sync-g2p-en: missing $DEST/checkpoint20.npz; set G2P_EN_SRC or G2P_EN_URL" >&2
  exit 3
fi
got=$(sha256sum "$DEST/checkpoint20.npz" | awk '{print $1}')
if [ "$got" != "$WANT" ]; then
  echo "sync-g2p-en: SHA MISMATCH expected $WANT got $got" >&2
  exit 1
fi
echo "ok  checkpoint20.npz  $got  -> $DEST/checkpoint20.npz"
