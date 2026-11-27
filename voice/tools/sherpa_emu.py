# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 the Ebook Reader contributors (holder list to be confirmed in legal review; see ../../LICENSE).
# Build-time tool, never shipped in the APK. It runs GPL-3.0 piper-tts/espeak-ng, so it carries the plain GPL header
# (without the ML Kit additional permission). See voice/tools/README.md.
"""Python emulation of sherpa-onnx v2.0.3 OfflineTtsVitsImpl::TokenizeFromLexicon
(sherpa-onnx/csrc/offline-tts-vits-impl.h, text-utils.cc). Used to evaluate lexicons at
corpus scale without the C++ runtime. Verified against the real runtime by
tools/verify_emu_vs_sherpa.py (debug 'phonemes=' output)."""
import unicodedata, re

PUNCT = set(",;:.!?")
SENT_END = set(".!?;:")

def nfc(s): return unicodedata.normalize("NFC", s)
def norm_key(s): return nfc(nfc(s).lower())
def is_word_char(ch):
    return unicodedata.category(ch)[0] in ("L", "M", "N")

def parse_lexicon(path):
    """-> (dict key -> list[str] phoneme strings (concatenated later), max_phrase_len).
    Mirrors ParseLexiconFile: '||' format, tokens split on whitespace; every codepoint of
    every phone becomes one token (VITS path)."""
    lex, maxlen = {}, 1
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line or line[0] == "#": continue
        if "||" in line:
            k, v = line.split("||", 1)
            key = norm_key(k.strip()); ph = v.split()
        else:
            parts = line.split(); key = norm_key(parts[0]); ph = parts[1:]
        if not key or not ph: continue
        # Note: later duplicates overwrite earlier ones (lexicon_[e.key] = ...)
        lex[key] = "".join(ph)
        n = len(re.findall(r"\w+|[^\w\s]", key)) + key.count(" ")  # over-estimate, like CountLexiconPhraseWords
        maxlen = max(maxlen, len(key.split()))
    return lex, maxlen

def tokenize(text, lex, maxlen, oov_log=None):
    """Return list of sentences, each a string of phoneme codepoints (before id mapping)."""
    text = nfc(text)
    sents, cur = [], ""
    for c in text:
        cur += c
        if c in SENT_END:
            sents.append(cur); cur = ""
    if cur: sents.append(cur)
    out = []
    for sent in sents:
        words, w = [], ""
        for c in sent:
            if c in " \t\n\r":
                if w: words.append(w); w = ""
            elif c in PUNCT:
                if w: words.append(w); w = ""
                words.append(c)
            else:
                w += c
        if w: words.append(w)
        if not words: continue
        cps = ""
        i, n = 0, len(words)
        def boundary():
            nonlocal cps
            if cps and cps[-1] != " ": cps += " "
        while i < n:
            if len(words[i]) == 1 and words[i] in PUNCT:
                cps += words[i]; i += 1; continue
            found = False
            for L in range(min(maxlen, n - i), 0, -1):
                phrase = " ".join(norm_key(x) for x in words[i:i+L])
                if phrase in lex:
                    boundary(); cps += lex[phrase]; i += L; found = True; break
            if found: continue
            # LookupPieces
            wd = words[i]; i += 1
            b, e = 0, len(wd)
            while b < e and not is_word_char(wd[b]): b += 1
            while e > b and not is_word_char(wd[e-1]): e -= 1
            core = wd[b:e]
            if not core:
                if oov_log is not None: oov_log.append(wd)
                continue
            k = norm_key(core)
            if k in lex:
                boundary(); cps += lex[k]; continue
            # SplitLexiconPieces + AssignLexiconPieceBoundaries
            pieces, piece, pending = [], "", True
            for ch in list(core) + [None]:
                if ch is not None and is_word_char(ch):
                    piece += ch; continue
                if piece:
                    pieces.append((piece, pending)); piece = ""; pending = False
                if ch is not None and ch != "-":
                    pending = True
            pend = False
            for ptxt, need in pieces:
                if need: pend = True
                kk = norm_key(ptxt)
                if kk in lex:
                    if pend: boundary()
                    pend = False
                    cps += lex[kk]
                elif oov_log is not None:
                    oov_log.append(ptxt)
        if cps: out.append(cps)
    return out
