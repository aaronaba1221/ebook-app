#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Build-time tool, never shipped in the APK. It runs GPL-3.0 piper-tts/espeak-ng, so it carries the plain GPL header
# (without the ML Kit additional permission). See voice/tools/README.md.
"""Build-time (offline, dev machine/CI) generator for the on-device English lexicon bundle.
   *** Uses espeak-ng via piper-tts (GPL-3.0). This script and its inputs must NEVER be shipped in the APK;
   only its data output (lexicon.txt, manifest.json) is bundled — see voice/LICENSE_AUDIT.md section D. ***
   Output: $VOICE_BUILD_DIR/out/bundle/{lexicon.txt, manifest.json}  (default voice/build/out/bundle/)
   Recipe: vocab(CMUdict keys U sherpa lexicon-en-us keys U Gutenberg vocab)
           -> espeak isolated pronunciation (same engine/voice/clusters as Piper training)
           -> overlay: in-context majority pronunciation for the top-N most frequent words
              (captures weak forms: to=tə, the=ðə, in=ɪn, ...)"""
import sys, os, re, json, hashlib, collections, importlib.metadata as md, datetime
sys.path.insert(0, os.path.dirname(__file__))
from common import *; from lexicons import *; from sherpa_emu import norm_key
TOPN = int(os.environ.get("TOPN", 3000))
BOOKS = ["1342", "11", "1661", "2701", "36", "120", "1260"]
sents = []
for b in BOOKS: sents += gutenberg_sentences(INPUTS/f"b_{b}.txt")
cmu = load_cmudict(INPUTS/"cmudict.dict", first_only=False)
off, _ = load_official(INPUTS/"lexicon-en-us.txt")
ok = lambda w: re.fullmatch(r"[a-z]+(?:'[a-z]+)*", w) is not None
vocab = {w for w in set(cmu) | {k for k in off if " " not in k} | {norm_key(w) for s in sents for w in re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)*", s)} if ok(w)}
B = espeak_isolated(sorted(vocab))
cm, cnt, used = context_majority(sents)
freq = {w: sum(c.values()) for w, c in cnt.items()}
top = sorted(freq, key=freq.get, reverse=True)[:TOPN]
lex = dict(B); overlay = {w: cm[w] for w in top if ok(w)}; lex.update(overlay)
rev = {v: k for k, v in PUA.items()}
def readable(p): return " ".join(p)           # one codepoint per whitespace-separated token (PUA stays PUA)
os.makedirs(OUT/"bundle", exist_ok=True)
with open(OUT/"bundle/lexicon.txt", "w", encoding="utf-8") as f:
    f.write("# word || phones (one Unicode codepoint per token; U+E000.. = Piper vowel clusters, see cluster_map.json)\n")
    for w in sorted(lex): f.write(f"{w} || {readable(lex[w])}\n")
sha = lambda p: hashlib.sha256(open(p, "rb").read()).hexdigest()
man = dict(created=datetime.datetime.now().astimezone().isoformat(), voice_config="en_US-hifi_tts_92-medium (piper_version %s)" % CFG.get("piper_version"),
           espeak_via="piper-tts " + md.version("piper-tts"), words=len(lex), overlay_words=len(overlay), topn=TOPN, books=BOOKS,
           context_sentences_used=used, cmudict="cmusphinx/cmudict cmudict.dict (BSD-style)", sherpa_lexicon_keys_used_as_wordlist_only=True,
           lexicon_sha256=sha(OUT/"bundle/lexicon.txt"), cluster_pua={k: hex(ord(v)) for k, v in PUA.items()})
json.dump(man, open(OUT/"bundle/manifest.json", "w"), indent=1)
print(json.dumps(man, indent=1)); print("lexicon.txt MB", os.path.getsize(OUT/"bundle/lexicon.txt")/1e6)
