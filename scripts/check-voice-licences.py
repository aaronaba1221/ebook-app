#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Voice-stack licence gate: espeak-ng RUNTIME/CODE and espeak-ng-data must not be in an APK; the generated lexicon
DATA is allowed only as the recorded exception in scripts/licence-policy.json ("voice_assets", decision 2026-11-27,
voice/LICENSE_AUDIT.md section D). Stdlib only. licence-report.py cannot do this: it only sees Maven modules.

Usage:
  scripts/check-voice-licences.py --variant play app/build/outputs/apk/play/release/app-play-release.apk
  scripts/check-voice-licences.py --variant free app/build/outputs/apk/free/release/app-free-release.apk
  scripts/check-voice-licences.py --tree .        # source tree: lexicon asset dir consistency only
  scripts/check-voice-licences.py --self-test     # synthetic APKs: forbidden items must fail, the lexicon data must pass
Inputs may be .apk/.aab/.aar/.zip files or directories (e.g. an unpacked APK). Exit codes: 0 ok, 1 policy failure, 2 usage error.
Checks per APK/dir entry: (1) path matches forbidden_in_apk.path_regex -> FAIL; (2) a .so containing a forbidden native symbol
string -> FAIL; (3) files in the exception's apk_asset_dir must be in allowed_files, and lexicon.txt needs lexicon.LICENSE
next to it, and the exception must list the variant. Tree check: lexicon.txt, if present, must match manifest.json's
lexicon_sha256 and the pinned espeak_via string, and lexicon.LICENSE must exist.
"""
import argparse, hashlib, io, json, os, re, sys, tempfile, zipfile
from pathlib import Path

POLICY = Path(__file__).with_name("licence-policy.json")


def load_policy(path):
    return json.load(open(path, encoding="utf-8"))["voice_assets"]


def entries(path):
    """Yield (name, reader) for every file in a zip-like archive or directory; names use '/'."""
    p = Path(path)
    if p.is_dir():
        for f in sorted(p.rglob("*")):
            if f.is_file():
                yield str(f.relative_to(p)).replace(os.sep, "/"), (lambda f=f: f.read_bytes())
    else:
        z = zipfile.ZipFile(p)
        for i in z.infolist():
            if not i.is_dir():
                yield i.filename, (lambda i=i, z=z: z.read(i))


def check_archive(path, variant, pol):
    fails = []
    fb = pol["forbidden_in_apk"]
    rx = [re.compile(r, re.I) for r in fb["path_regex"]]
    syms = [s.encode() for s in fb["native_symbols"]]
    exc = pol["recorded_exceptions"]
    names = []
    n = 0
    for name, read in entries(path):
        n += 1
        names.append(name)
        if any(r.search(name) for r in rx):
            fails.append(f"{name}  FORBIDDEN path (espeak-ng runtime/code or espeak-ng-data)")
            continue
        if name.endswith(".so"):
            data = read()
            hit = [s.decode() for s in syms if s in data]
            if hit:
                fails.append(f"{name}  FORBIDDEN native symbol(s): {', '.join(hit)}")
    nameset = set(names)
    for e in exc:
        d = e["apk_asset_dir"].rstrip("/") + "/"
        inside = [x for x in names if x.startswith(d) or ("/" + d) in ("/" + x)]
        if not inside:
            continue
        if variant not in e["flavours"]:
            fails.append(f"{d}*  exception '{e['id']}' does not list flavour '{variant}'")
        for x in inside:
            base = x.rsplit("/", 1)[-1]
            if base not in e["allowed_files"]:
                fails.append(f"{x}  not an allowed file of exception '{e['id']}' (allowed: {', '.join(e['allowed_files'])})")
        for req in e["required_files"]:
            if not any(x.endswith("/" + req) or x == req for x in inside):
                fails.append(f"{d}{req}  REQUIRED next to the lexicon by exception '{e['id']}' but missing")
    return n, fails


def check_tree(root, pol):
    fails = []
    for e in pol["recorded_exceptions"]:
        d = Path(root) / e["asset_dir"]
        lex = d / "lexicon.txt"
        for req in e["required_files"]:
            if not (d / req).is_file():
                fails.append(f"{d / req}  REQUIRED by exception '{e['id']}' but missing")
        if d.is_dir():
            for f in d.iterdir():
                if f.is_file() and f.name not in e["allowed_files"]:
                    fails.append(f"{f}  not an allowed file of exception '{e['id']}'")
        if lex.is_file():
            man = d / "manifest.json"
            if not man.is_file():
                fails.append(f"{man}  REQUIRED next to lexicon.txt but missing")
            else:
                m = json.load(open(man, encoding="utf-8"))
                sha = hashlib.sha256(lex.read_bytes()).hexdigest()
                if m.get("lexicon_sha256") != sha:
                    fails.append(f"{lex}  sha256 {sha[:12]}.. != manifest lexicon_sha256 {str(m.get('lexicon_sha256'))[:12]}..")
                if not str(m.get("espeak_via", "")).startswith("piper-tts 1.8.0"):
                    fails.append(f"{man}  espeak_via '{m.get('espeak_via')}' is not the pinned piper-tts 1.8.0")
    return fails


def make_zip(path, files):
    with zipfile.ZipFile(path, "w") as z:
        for k, v in files.items():
            z.writestr(k, v)


def self_test(pol):
    ok = True
    d = Path(tempfile.mkdtemp())
    base = {"classes.dex": b"dex", "lib/arm64-v8a/libsherpa-onnx-jni.so": b"\x7fELF espeak-ng is no longer used; use an external phonemizer (e.g. piper_phonemize) instead",
            "assets/voice/lexicon/lexicon.txt": b"a || a", "assets/voice/lexicon/lexicon.LICENSE": b"GPL"}
    cases = [
        ("play: lexicon data + sherpa deprecation string only", "play", base, True),
        ("free: lexicon data only", "free", base, True),
        ("play: libespeak-ng.so", "play", {**base, "lib/arm64-v8a/libespeak-ng.so": b"x"}, False),
        ("play: espeak-ng-data/", "play", {**base, "assets/espeak-ng-data/en_dict": b"x"}, False),
        ("play: espeak-ng-data/ nested under another asset dir", "play", {**base, "assets/voice/espeak-ng-data/phondata": b"x"}, False),
        ("play: espeakbridge.so", "play", {**base, "lib/arm64-v8a/espeakbridge.cpython.so": b"x"}, False),
        ("play: .so exporting espeak_Initialize", "play", {**base, "lib/arm64-v8a/libfoo.so": b"..espeak_Initialize.."}, False),
        ("free: libespeak-ng.so (no recorded exception)", "free", {**base, "lib/arm64-v8a/libespeak-ng.so": b"x"}, False),
        ("play: lexicon without lexicon.LICENSE", "play", {k: v for k, v in base.items() if not k.endswith("LICENSE")}, False),
        ("play: stray file in the lexicon dir", "play", {**base, "assets/voice/lexicon/espeak_rules.bin": b"x"}, False),
    ]
    for i, (label, variant, files, want_ok) in enumerate(cases):
        z = d / f"t{i}.apk"
        make_zip(z, files)
        _, fails = check_archive(z, variant, pol)
        res = (not fails)
        good = (res == want_ok)
        ok &= good
        print(f"  {'PASS' if good else 'BAD '} self-test: {label}: {'ok' if res else 'FAIL'} (expected {'ok' if want_ok else 'FAIL'})")
    return ok


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("paths", nargs="*")
    ap.add_argument("--variant", choices=["play", "free"])
    ap.add_argument("--policy", default=str(POLICY))
    ap.add_argument("--tree")
    ap.add_argument("--self-test", action="store_true")
    a = ap.parse_args()
    pol = load_policy(a.policy)
    rc = 0
    if a.self_test:
        print("check-voice-licences self-test:")
        return 0 if self_test(pol) else 1
    if not a.paths and not a.tree:
        ap.error("give an APK/dir, --tree DIR, or --self-test")
    if a.paths and not a.variant:
        ap.error("--variant is required when scanning an APK")
    if a.tree:
        f = check_tree(a.tree, pol)
        print(f"check-voice-licences [tree {a.tree}]: {'FAIL' if f else 'ok'}")
        for x in f:
            print("  FAIL " + x)
        rc |= 1 if f else 0
    for p in a.paths:
        if not Path(p).exists():
            print("no such input:", p, file=sys.stderr); return 2
        n, f = check_archive(p, a.variant, pol)
        print(f"check-voice-licences [{a.variant}] {p}: {n} files, {'FAIL' if f else 'ok'}")
        for x in f:
            print("  FAIL " + x)
        rc |= 1 if f else 0
    return rc


if __name__ == "__main__":
    sys.exit(main())
