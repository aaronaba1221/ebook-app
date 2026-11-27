# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Build-time tool, never shipped in the APK. It runs GPL-3.0 piper-tts/espeak-ng, so it carries the plain GPL header
# (without the ML Kit additional permission). See voice/tools/README.md.
"""Shared helpers for the lexicon/phoneme-consistency prototypes.

Offline build/eval tooling only. NOT shipped in the APK. Uses piper-tts (GPL, bundles
espeak-ng) as the *reference* phonemizer for testing.
"""
import json, os, re, unicodedata, pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
# Build directory (git-ignored by the repo-wide "build/" rule): inputs are fetched into BUILD/inputs by fetch_inputs.sh,
# generated files go to BUILD/out. Override with VOICE_BUILD_DIR.
BUILD = pathlib.Path(os.environ.get("VOICE_BUILD_DIR", ROOT / "build")).resolve()
INPUTS = BUILD / "inputs"
OUT = BUILD / "out"
HIFI_JSON = INPUTS / "en_US-hifi_tts_92-medium.onnx.json"

def load_cfg(path=HIFI_JSON):
    return json.load(open(path, encoding="utf-8"))

def clusters_from_cfg(cfg):
    return [tuple(x) for x in cfg.get("vowel_clusters") or []]

# Private-use stand-ins for the merged "vowel cluster" symbols (single codepoint each),
# because sherpa-onnx's tokens.txt reader requires exactly one Unicode codepoint per symbol.
PUA_BASE = 0xE000
def cluster_to_pua(clusters, cfg=None):
    """Single source of truth = order of multi-codepoint keys in the voice config's phoneme_id_map
    (identical to tools/make_tokens.py, which writes tokens.txt/cluster_map.json)."""
    cfg = cfg or load_cfg()
    keys = [k for k in cfg["phoneme_id_map"] if len(k) != 1]
    return {k: chr(PUA_BASE + i) for i, k in enumerate(keys)}

def merge_clusters_str(s, clusters):
    """Greedy longest-match merge on a string of codepoints, same as piper's
    _merge_known_vowel_clusters (adjacent codepoints only)."""
    keys = sorted({"".join(c) for c in clusters}, key=len, reverse=True)
    out, i = [], 0
    while i < len(s):
        for k in keys:
            if s.startswith(k, i):
                out.append(k); i += len(k); break
        else:
            out.append(s[i]); i += 1
    return out  # list of symbols

# --- Gutenberg text prep -------------------------------------------------
def gutenberg_sentences(path, maxn=None):
    t = open(path, encoding="utf-8", errors="ignore").read()
    a = t.find("*** START"); b = t.find("*** END")
    if a != -1: t = t[t.find("\n", a):]
    if b != -1: t = t[:t.find("*** END")]
    t = t.replace("\r", "")
    paras = re.split(r"\n\s*\n", t)
    sents = []
    for p in paras:
        p = " ".join(p.split())
        p = p.replace("--", ", ").replace("_", "")
        p = re.sub(r"[“”\"]", "", p)
        p = p.replace("’", "'").replace("‘", "").replace("`", "")
        p = re.sub(r"(?<![A-Za-z])'|'(?![A-Za-z])", "", p)  # drop quote-marks that are not apostrophes
        for s in re.split(r"(?<=[.!?])\s+", p):
            s = s.strip()
            if not (25 <= len(s) <= 200): continue
            if not re.fullmatch(r"[A-Za-z' ,.;:!?-]+", s): continue
            if re.search(r"\b(Mr|Mrs|Dr|St|Ms|Mme)\.", s): continue   # abbreviations: normalizer's job, tested separately
            if s[-1] not in ".!?": continue
            sents.append(s)
    return sents
