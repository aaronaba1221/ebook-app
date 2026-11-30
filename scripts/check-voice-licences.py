#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Voice-stack licence gate: espeak-ng RUNTIME/CODE and espeak-ng-data must not be in an APK; the generated lexicon
DATA is allowed only as the recorded exception in scripts/licence-policy.json ("voice_assets", decision 2026-11-27,
voice/LICENSE_AUDIT.md section D). assets/voice/candidate and assets/voice/g2p are sha256-pinned allow-lists
(asset_allowlists; Gauge r6b, 2026-11-30): unlisted files fail; optional files (the gitignored, fetched model.ort)
may be absent, but if present must match sha256 and bytes. Stdlib only. licence-report.py cannot do this: it only
sees Maven modules.

Usage:
  scripts/check-voice-licences.py --variant play app/build/outputs/apk/play/release/app-play-release.apk
  scripts/check-voice-licences.py --variant free app/build/outputs/apk/free/release/app-free-release.apk
  scripts/check-voice-licences.py --tree .        # source tree: lexicon + allow-listed voice asset dirs
  scripts/check-voice-licences.py --self-test     # synthetic APKs: forbidden items must fail, lexicon data and allow-lists must pass
Inputs may be .apk/.aab/.aar/.zip files or directories (e.g. an unpacked APK). Exit codes: 0 ok, 1 policy failure, 2 usage error.
Checks per APK/dir entry: (1) path matches forbidden_in_apk.path_regex -> FAIL; (2) a .so containing a forbidden native symbol
string -> FAIL; (3) files in the exception's apk_asset_dir must be in allowed_files, and lexicon.txt needs lexicon.LICENSE
next to it, and the exception must list the variant; (4) files in each asset_allowlists apk_asset_dir must be listed,
non-optional files must be present, and sha256 (and bytes, if pinned) must match; optional files may be absent.
Tree check: lexicon.txt, if present, must match manifest.json's lexicon_sha256 and the pinned espeak_via string, and
lexicon.LICENSE must exist; allow-listed dirs are checked the same way (optional files may be missing).
"""
import argparse, hashlib, json, os, re, sys, tempfile, zipfile
from pathlib import Path

POLICY = Path(__file__).with_name("licence-policy.json")


def load_policy(path):
    return json.load(open(path, encoding="utf-8"))["voice_assets"]


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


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


def rel_in_apk_dir(name, apk_dir):
    """Return the path of name relative to apk_dir, or None if name is not under it.

    Matches both 'assets/voice/candidate/tokens.txt' and AAB-style
    'base/assets/voice/candidate/tokens.txt'.
    """
    d = apk_dir.rstrip("/") + "/"
    if name.startswith(d):
        return name[len(d):]
    marker = "/" + d
    found = ("/" + name).find(marker)
    if found >= 0:
        return ("/" + name)[found + len(marker):]
    return None


def _hex_sha(spec):
    sha = spec.get("sha256", "")
    return str(sha).lower()


def check_allowlist(listing, found, *, dir_label, require_non_optional, variant, fails):
    """found: relpath -> (size, sha256_hex). relpaths use '/'."""
    if variant is not None and variant not in listing.get("flavours", []):
        if found:
            fails.append(
                f"{dir_label}*  allow-list '{listing['id']}' does not list flavour '{variant}'"
            )
        # Still report unlisted / sha mismatches so a wrong flavour is not the only signal.
    filespec = listing["files"]
    for rel in sorted(found):
        if rel not in filespec:
            allowed = ", ".join(filespec)
            fails.append(
                f"{dir_label}{rel}  not on allow-list '{listing['id']}' (allowed: {allowed})"
            )
    for name, spec in filespec.items():
        optional = bool(spec.get("optional"))
        if name not in found:
            if require_non_optional and not optional:
                fails.append(
                    f"{dir_label}{name}  REQUIRED by allow-list '{listing['id']}' but missing"
                )
            continue
        size, sha = found[name]
        if "bytes" in spec and size != int(spec["bytes"]):
            fails.append(
                f"{dir_label}{name}  size {size} != pinned bytes {spec['bytes']} "
                f"(allow-list '{listing['id']}')"
            )
        want = _hex_sha(spec)
        if want and sha != want:
            fails.append(
                f"{dir_label}{name}  sha256 {sha[:12]}.. != pinned {want[:12]}.. "
                f"(allow-list '{listing['id']}')"
            )


def check_archive(path, variant, pol):
    fails = []
    fb = pol["forbidden_in_apk"]
    rx = [re.compile(r, re.I) for r in fb["path_regex"]]
    syms = [s.encode() for s in fb["native_symbols"]]
    exc = pol["recorded_exceptions"]
    names = []
    n = 0
    hashed = {}  # name -> (size, sha)
    allow = pol.get("asset_allowlists", [])
    need_hash_prefix = tuple(
        a["apk_asset_dir"].rstrip("/") + "/" for a in allow
    )

    def needs_hash(name):
        if any(name.startswith(p) or ("/" + p) in ("/" + name) for p in need_hash_prefix):
            return True
        return False

    for name, read in entries(path):
        n += 1
        names.append(name)
        if any(r.search(name) for r in rx):
            fails.append(f"{name}  FORBIDDEN path (espeak-ng runtime/code or espeak-ng-data)")
            continue
        data = None
        if name.endswith(".so"):
            data = read()
            hit = [s.decode() for s in syms if s in data]
            if hit:
                fails.append(f"{name}  FORBIDDEN native symbol(s): {', '.join(hit)}")
        if needs_hash(name):
            if data is None:
                data = read()
            hashed[name] = (len(data), sha256_bytes(data))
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
    for listing in allow:
        found = {}
        for name, meta in hashed.items():
            rel = rel_in_apk_dir(name, listing["apk_asset_dir"])
            if rel is not None:
                found[rel] = meta
        # Also catch files we failed to hash (shouldn't happen) via names.
        for name in nameset:
            rel = rel_in_apk_dir(name, listing["apk_asset_dir"])
            if rel is not None and rel not in found:
                # Unhashed: still an unlisted/listed file; hash now.
                # Not in hashed because needs_hash missed it — treat as present with unknown sha so size/sha checks fail closed.
                found[rel] = (-1, "")
        check_allowlist(
            listing,
            found,
            dir_label=listing["apk_asset_dir"].rstrip("/") + "/",
            require_non_optional=bool(found),
            variant=variant,
            fails=fails,
        )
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
    for listing in pol.get("asset_allowlists", []):
        d = Path(root) / listing["asset_dir"]
        found = {}
        if d.is_dir():
            for f in sorted(d.rglob("*")):
                if f.is_file():
                    rel = f.relative_to(d).as_posix()
                    data = f.read_bytes()
                    found[rel] = (len(data), sha256_bytes(data))
        # Tree: committed (non-optional) files must be present even if the directory was removed.
        check_allowlist(
            listing,
            found,
            dir_label=str(d).rstrip("/") + "/",
            require_non_optional=True,
            variant=None,  # tree has no flavour; allow-lists are flavour-agnostic here
            fails=fails,
        )
    return fails


def make_zip(path, files):
    with zipfile.ZipFile(path, "w") as z:
        for k, v in files.items():
            z.writestr(k, v)


def _allowlist_fixture():
    """Tiny-file allow-lists for self-test; production pins are exercised by --tree on the repo."""
    tok, g2p, ort = b"tok\n", b"npz", b"ort"
    return {
        "asset_allowlists": [
            {
                "id": "test-candidate",
                "flavours": ["play", "free"],
                "asset_dir": "tts/src/main/assets/voice/candidate",
                "apk_asset_dir": "assets/voice/candidate",
                "files": {
                    "tokens.txt": {"sha256": sha256_bytes(tok)},
                    "model.ort": {"sha256": sha256_bytes(ort), "bytes": len(ort), "optional": True},
                },
            },
            {
                "id": "test-g2p",
                "flavours": ["play", "free"],
                "asset_dir": "tts/src/main/assets/voice/g2p",
                "apk_asset_dir": "assets/voice/g2p",
                "files": {
                    "checkpoint20.npz": {"sha256": sha256_bytes(g2p), "bytes": len(g2p)},
                },
            },
        ],
        "bytes": {"tokens.txt": tok, "checkpoint20.npz": g2p, "model.ort": ort},
    }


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

    # Allow-list cases use a fixture policy so we do not need the 64 MiB model.ort.
    fx = _allowlist_fixture()
    b = fx["bytes"]
    apol = {
        "forbidden_in_apk": pol["forbidden_in_apk"],
        "recorded_exceptions": pol["recorded_exceptions"],
        "asset_allowlists": fx["asset_allowlists"],
    }
    sidecars = {
        **base,
        "assets/voice/candidate/tokens.txt": b["tokens.txt"],
        "assets/voice/g2p/checkpoint20.npz": b["checkpoint20.npz"],
    }
    allow_cases = [
        ("play: candidate+g2p allow-list, model.ort absent", "play", sidecars, True),
        ("free: candidate+g2p allow-list, model.ort absent", "free", sidecars, True),
        ("play: candidate allow-list with matching model.ort", "play", {**sidecars, "assets/voice/candidate/model.ort": b["model.ort"]}, True),
        ("play: aab-style path under base/ for allow-listed sidecars", "play", {
            "classes.dex": b"dex",
            "base/assets/voice/lexicon/lexicon.txt": b"a || a",
            "base/assets/voice/lexicon/lexicon.LICENSE": b"GPL",
            "base/assets/voice/candidate/tokens.txt": b["tokens.txt"],
            "base/assets/voice/g2p/checkpoint20.npz": b["checkpoint20.npz"],
        }, True),
        ("play: candidate model.ort sha mismatch", "play", {**sidecars, "assets/voice/candidate/model.ort": b"nope"}, False),
        ("play: candidate model.ort size mismatch", "play", {**sidecars, "assets/voice/candidate/model.ort": b["model.ort"] + b"!"}, False),
        ("play: stray file in candidate dir", "play", {**sidecars, "assets/voice/candidate/extra.bin": b"x"}, False),
        ("play: stray file in g2p dir", "play", {**sidecars, "assets/voice/g2p/extra.bin": b"x"}, False),
        ("play: tokens.txt sha mismatch", "play", {**sidecars, "assets/voice/candidate/tokens.txt": b"wrong"}, False),
        ("play: checkpoint20.npz sha mismatch", "play", {**sidecars, "assets/voice/g2p/checkpoint20.npz": b"wrong"}, False),
        ("play: g2p dir present but checkpoint missing", "play", {**base, "assets/voice/candidate/tokens.txt": b["tokens.txt"], "assets/voice/g2p/README.md": b"x"}, False),
    ]
    for i, (label, variant, files, want_ok) in enumerate(allow_cases):
        z = d / f"a{i}.apk"
        make_zip(z, files)
        _, fails = check_archive(z, variant, apol)
        res = (not fails)
        good = (res == want_ok)
        ok &= good
        extra = "" if good or res == want_ok else ""
        if not good:
            extra = " [" + "; ".join(fails) + "]"
        print(f"  {'PASS' if good else 'BAD '} self-test: {label}: {'ok' if res else 'FAIL'} (expected {'ok' if want_ok else 'FAIL'}){extra}")

    # Tree: optional model.ort may be absent; unlisted files fail; non-optional files are required.
    tree = d / "tree"
    (tree / "tts/src/main/assets/voice/candidate").mkdir(parents=True)
    (tree / "tts/src/main/assets/voice/g2p").mkdir(parents=True)
    (tree / "tts/src/main/assets/voice/candidate/tokens.txt").write_bytes(b["tokens.txt"])
    (tree / "tts/src/main/assets/voice/g2p/checkpoint20.npz").write_bytes(b["checkpoint20.npz"])
    # lexicon dir omitted: recorded_exceptions still require lexicon.LICENSE when checking a real tree,
    # so use a policy with no lexicon exception for this tree-only case.
    tpol = {
        "forbidden_in_apk": pol["forbidden_in_apk"],
        "recorded_exceptions": [],
        "asset_allowlists": fx["asset_allowlists"],
    }
    f = check_tree(tree, tpol)
    good = not f
    ok &= good
    print(f"  {'PASS' if good else 'BAD '} self-test: tree allow-list, model.ort absent: {'ok' if good else 'FAIL'} (expected ok)"
          + ("" if good else " [" + "; ".join(f) + "]"))

    (tree / "tts/src/main/assets/voice/candidate/model.ort").write_bytes(b["model.ort"])
    f = check_tree(tree, tpol)
    good = not f
    ok &= good
    print(f"  {'PASS' if good else 'BAD '} self-test: tree allow-list, matching model.ort: {'ok' if good else 'FAIL'} (expected ok)"
          + ("" if good else " [" + "; ".join(f) + "]"))

    (tree / "tts/src/main/assets/voice/candidate/model.ort").write_bytes(b"nope")
    f = check_tree(tree, tpol)
    good = bool(f)
    ok &= good
    print(f"  {'PASS' if good else 'BAD '} self-test: tree allow-list, model.ort sha mismatch: {'FAIL' if f else 'ok'} (expected FAIL)")

    (tree / "tts/src/main/assets/voice/candidate/model.ort").write_bytes(b["model.ort"])
    (tree / "tts/src/main/assets/voice/candidate/stray.bin").write_bytes(b"x")
    f = check_tree(tree, tpol)
    good = bool(f)
    ok &= good
    print(f"  {'PASS' if good else 'BAD '} self-test: tree allow-list, stray file: {'FAIL' if f else 'ok'} (expected FAIL)")

    (tree / "tts/src/main/assets/voice/candidate/stray.bin").unlink()
    (tree / "tts/src/main/assets/voice/g2p/checkpoint20.npz").unlink()
    f = check_tree(tree, tpol)
    good = bool(f)
    ok &= good
    print(f"  {'PASS' if good else 'BAD '} self-test: tree allow-list, required g2p file missing: {'FAIL' if f else 'ok'} (expected FAIL)")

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
