# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Build-time tool, never shipped in the APK. It runs GPL-3.0 piper-tts/espeak-ng, so it carries the plain GPL header
# (without the ML Kit additional permission). See voice/tools/README.md.
"""Lexicon builders (offline). Every lexicon is a dict: normalized word -> phoneme string of
single codepoints, with Piper vowel clusters replaced by private-use stand-ins (see common.py)."""
import re, unicodedata, collections
from common import *
from ref_phonemize import ref_symbols
from sherpa_emu import parse_lexicon, norm_key

CFG = load_cfg(); CL = clusters_from_cfg(CFG); PUA = cluster_to_pua(CL)

def to_pua_string(symbols):
    return "".join(PUA.get(s, s) if len(s) > 1 else s for s in symbols)

def pua_encode_str(s):
    s = unicodedata.normalize("NFD", s)
    return to_pua_string(merge_clusters_str(s, CL))

def load_official(path):
    lex, ml = parse_lexicon(path)
    return {k: pua_encode_str(v) for k, v in lex.items()}, ml

def espeak_isolated(words):
    out = {}
    for w in words:
        sy = ref_symbols(w)
        flat = [x for s in sy for x in s]
        out[w] = to_pua_string(flat)
    return out

WORD_RE = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|[,.;:!?]")
def context_pairs(sentence):
    """Align input words with espeak phoneme words in context. -> list[(word, phon)] or None."""
    sy = ref_symbols(sentence)
    flat = []
    for s in sy:
        if flat and flat[-1] != " ": flat.append(" ")
        flat += s
    ph = to_pua_string(flat)
    pw = [re.sub(r"[,.;:!?]+$", "", x) for x in ph.split(" ")]
    pw = [x for x in pw if x]
    ws = [w for w in WORD_RE.findall(sentence) if w not in ",.;:!?"]
    if len(ws) != len(pw): return None
    return list(zip(ws, pw))

def context_majority(sentences):
    cnt = collections.defaultdict(collections.Counter)
    used = 0
    for s in sentences:
        pr = context_pairs(s)
        if pr is None: continue
        used += 1
        for w, p in pr: cnt[norm_key(w)][p] += 1
    return {w: c.most_common(1)[0][0] for w, c in cnt.items()}, cnt, used

ARPA = {"AA":"ɑː","AE":"æ","AH":"ʌ","AO":"ɔː","AW":"aʊ","AY":"aɪ","EH":"ɛ","ER":"ɜː","EY":"eɪ","IH":"ɪ","IY":"iː",
        "OW":"oʊ","OY":"ɔɪ","UH":"ʊ","UW":"uː",
        "B":"b","CH":"tʃ","D":"d","DH":"ð","F":"f","G":"ɡ","HH":"h","JH":"dʒ","K":"k","L":"l","M":"m","N":"n",
        "NG":"ŋ","P":"p","R":"ɹ","S":"s","SH":"ʃ","T":"t","TH":"θ","V":"v","W":"w","Y":"j","Z":"z","ZH":"ʒ"}
def arpa_to_ipa(phs):
    out = []
    for p in phs:
        m = re.fullmatch(r"([A-Z]+)([012])?", p)
        base, st = m.group(1), m.group(2)
        if base in ("AH",) and st == "0": ipa = "ə"
        elif base == "ER" and st == "0": ipa = "ɚ"
        elif base == "IY" and st == "0": ipa = "i"
        elif base == "IH" and st == "0": ipa = "ɪ"
        else: ipa = ARPA[base]
        if base in "AA AE AH AO AW AY EH ER EY IH IY OW OY UH UW".split():
            if st == "1": out.append("ˈ")
            elif st == "2": out.append("ˌ")
        out.append(ipa)
    return "".join(out)

def load_cmudict(path, first_only=True):
    lex = {}
    for line in open(path, encoding="utf-8"):
        parts = line.split("#")[0].split()
        if not parts: continue
        w = parts[0]
        if "(" in w:
            if first_only: continue
            w = w[:w.index("(")]
        lex.setdefault(norm_key(w), pua_encode_str(arpa_to_ipa(parts[1:])))
    return lex
