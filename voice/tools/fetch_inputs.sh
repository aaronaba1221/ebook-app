#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Fetch the exact inputs of the lexicon generator into $VOICE_BUILD_DIR/inputs (default voice/build/inputs) and verify
# every file against inputs.sha256. Build-time only. Nothing fetched here is shipped in the APK or committed.
set -euo pipefail
cd "$(dirname "$0")"
BUILD="${VOICE_BUILD_DIR:-$(cd .. && pwd)/build}"; IN="$BUILD/inputs"; mkdir -p "$IN"
get() { [[ -s "$IN/$1" ]] || curl -fsSL --retry 3 -o "$IN/$1" "$2"; }

# CMUdict (BSD-2-style, CMU), pinned commit 74790861f652b15e4ac49015a90074ad62a27690 (2025-10-24)
get cmudict.dict "https://raw.githubusercontent.com/cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690/cmudict.dict"

# Project Gutenberg texts (US public domain) via the GITenberg mirror, pinned commits (the overlay vocabulary/contexts)
gt() { get "b_$1.txt" "https://raw.githubusercontent.com/GITenberg/$2/$3/$1.txt"; }
gt 11   Alice-s-Adventures-in-Wonderland_11   7f18748e114b994d5d9454d5793581bc0b9cf9d7
gt 36   The-War-of-the-Worlds_36              8b08fa3a7cbef117c80b2b437adc46e75c37dbf0
gt 120  Treasure-Island_120                   46f38f7b63dbda34415ce29ef5548023a8ba8dda
gt 1260 Jane-Eyre_1260                        d8976a3c05269fb2ecb83d4575d82c6c2abe0012
gt 1342 Pride-and-Prejudice_1342              81db45c9c48c592f0b77f01fc59e677ad0a5634e
gt 1661 The-Adventures-of-Sherlock-Holmes_1661 7e5dd2703fbf503c004063e96ab7c61262375e5f
gt 2701 Moby-Dick--Or-The-Whale_2701          bdf1948e6cd00963730971e5624e764a35f238c3

# sherpa-onnx published English lexicon: used ONLY as a word list (its keys), never its pronunciations.
# This release asset is mutable (updated 2026-10-13 when pinned); the sha256 check below catches changes.
get lexicon-en-us.txt "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt"

# Voice config of the base voice (phoneme_id_map and vowel_clusters), rhasspy/piper-voices at commit 5ec43b186ef915a195d3ddbcfd9916e76c503c3f
get en_US-hifi_tts_92-medium.onnx.json "https://huggingface.co/rhasspy/piper-voices/resolve/5ec43b186ef915a195d3ddbcfd9916e76c503c3f/en/en_US/hifi_tts_92/medium/en_US-hifi_tts_92-medium.onnx.json"

(cd "$IN" && sha256sum -c "$OLDPWD/inputs.sha256")
