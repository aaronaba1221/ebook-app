# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Build-time tool, never shipped in the APK. It runs GPL-3.0 piper-tts/espeak-ng, so it carries the plain GPL header
# (without the ML Kit additional permission). See voice/tools/README.md.
"""Reference phonemization = exactly what Piper training/inference does (piper-tts 1.8.0,
GPL, bundles espeak-ng). TEST/BUILD-TIME ONLY."""
import functools
from piper.phonemize_espeak import EspeakPhonemizer
from common import load_cfg, clusters_from_cfg

@functools.lru_cache(maxsize=1)
def _p(): return EspeakPhonemizer()

def ref_symbols(text, cfg=None, voice="en-us"):
    """-> list of symbols (clusters merged) for the whole text, clauses concatenated,
    plus list of per-piper-sentence symbol lists."""
    cfg = cfg or load_cfg()
    cl = {tuple(c) for c in clusters_from_cfg(cfg)}
    sents = _p().phonemize(voice, text, vowel_clusters=cl)
    return sents
