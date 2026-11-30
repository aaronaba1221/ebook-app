#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""L-G01 check (Gauge round 4 P2 / play-release-checklist):

1. Every assets/LICENSE and assets/licenses/* text in the given APKs is byte-identical
   to the repository file named in scripts/l-g01-map.json, and the APK has no extra
   licence assets.
2. Optional: every module in a licence-report TSV is covered by a notices-screen
   entry in that map, and every maven or native notice for the variant has at least one
   module (a report entry the screen omits, or a screen maven/native entry missing
   from the report, fails). native:<id> rows match notices with kind=native and
   native_id=<id>.
3. NOTICE (repository) must not contain TODO, and must contain the required
   substrings from scripts/native-licences.json (kissfft, utf8proc, nlohmann/json,
   Eigen, Kaldi legal notices).

Usage:
  python3 scripts/check-l-g01.py --self-test
  python3 scripts/check-l-g01.py --repo . --apk app-play-release-unsigned.apk \\
      --variant play --report build/licence/licence-play.tsv
Exit 0 ok, 1 mismatch, 2 usage.
"""
from __future__ import annotations

import argparse
import json
import sys
import tempfile
import zipfile
from pathlib import Path

MAP_NAME = "l-g01-map.json"


def load_map(path: Path) -> dict:
    data = json.loads(path.read_text())
    if "assets" not in data or "notices" not in data:
        raise SystemExit(f"check-l-g01: {path} is missing assets or notices")
    return data


def check_apk(apk: Path, repo: Path, assets: dict[str, str]) -> list[str]:
    fails = []
    expected = {f"assets/{rel}": repo_rel for rel, repo_rel in assets.items()}
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        licence_names = {n for n in names if n == "assets/LICENSE" or n.startswith("assets/licenses/")}
        # directory entries
        licence_names = {n for n in licence_names if not n.endswith("/")}
        for apk_path, repo_rel in expected.items():
            src = repo / repo_rel
            if not src.is_file():
                fails.append(f"{apk}: repo file missing: {repo_rel}")
                continue
            if apk_path not in names:
                fails.append(f"{apk}: {apk_path} MISSING")
                continue
            got = z.read(apk_path)
            want = src.read_bytes()
            if got != want:
                fails.append(f"{apk}: {apk_path} DIFFERS from {repo_rel} ({len(got)} vs {len(want)} bytes)")
            else:
                print(f"{apk}: {apk_path} byte-identical to {repo_rel} ({len(got)} B)")
        extra = sorted(licence_names - set(expected))
        for n in extra:
            fails.append(f"{apk}: unexpected licence asset {n}")
    return fails



NATIVE_LICENCES = "native-licences.json"


def check_notice_native(notice: Path, native_path: Path) -> list[str]:
    fails = []
    if not notice.is_file():
        return [f"{notice}: NOTICE file missing"]
    body = notice.read_text()
    if "TODO" in body:
        fails.append(f"{notice}: still contains TODO")
    data = json.loads(native_path.read_text())
    for c in data["components"]:
        for needle in c.get("notice_must_contain") or []:
            if needle not in body:
                fails.append(f"{notice}: missing {c['id']!r} text: {needle!r}")
            else:
                print(f"{notice}: found {c['id']!r} text ({needle[:48]}…)")
    return fails


def group_matches(group: str, prefix: str) -> bool:
    return group == prefix or group.startswith(prefix + ".")


def applicable_notices(notices: list[dict], variant: str | None) -> list[dict]:
    out = []
    for n in notices:
        v = n.get("variant")
        if v and variant and v != variant:
            continue
        if v and not variant:
            continue
        out.append(n)
    return out


def longest_maven_match(group: str, notices: list[dict]) -> dict | None:
    matches = []
    for n in notices:
        if n.get("kind") != "maven":
            continue
        for prefix in n.get("groups") or []:
            if group_matches(group, prefix):
                matches.append((len(prefix), n))
    if not matches:
        return None
    matches.sort(key=lambda t: t[0], reverse=True)
    return matches[0][1]


def check_report(tsv: Path, notices: list[dict], variant: str) -> list[str]:
    fails = []
    lines = tsv.read_text().splitlines()
    if not lines or not lines[0].startswith("module\t"):
        return [f"{tsv}: not a licence-report TSV (missing header)"]
    modules = []
    for line in lines[1:]:
        if not line.strip():
            continue
        module = line.split("\t", 1)[0]
        if ":" not in module:
            fails.append(f"{tsv}: bad module row: {line}")
            continue
        modules.append(module)
    applicable = applicable_notices(notices, variant)
    hits: dict[str, int] = {
        n["component"]: 0
        for n in applicable
        if n.get("kind") in ("maven", "native")
    }
    native_by_id = {n["native_id"]: n for n in applicable if n.get("kind") == "native" and n.get("native_id")}
    for module in modules:
        if module.startswith("native:"):
            nid = module.split(":", 1)[1]
            notice = native_by_id.get(nid)
            if notice is None:
                fails.append(f"{tsv}: {module} has no notices-screen entry")
            else:
                hits[notice["component"]] = hits.get(notice["component"], 0) + 1
            continue
        group = module.split(":", 1)[0]
        notice = longest_maven_match(group, applicable)
        if notice is None:
            fails.append(f"{tsv}: {module} has no notices-screen entry")
        else:
            hits[notice["component"]] = hits.get(notice["component"], 0) + 1
    for component, count in sorted(hits.items()):
        if count == 0:
            fails.append(f"{tsv}: notices-screen entry {component!r} has no licence-report module")
        else:
            print(f"{tsv}: {component} covers {count} modules")
    return fails


def self_test() -> int:
    repo = Path(tempfile.mkdtemp(prefix="lg01-repo-"))
    (repo / "LIC_A").write_bytes(b"alpha-text")
    (repo / "LIC_B").write_bytes(b"beta-text")
    mapping = {
        "assets": {"LICENSE": "LIC_A", "licenses/NOTICE": "LIC_B"},
        "notices": [
            {"component": "App", "kind": "first_party"},
            {"component": "AndroidX family", "kind": "maven", "groups": ["androidx", "org.jetbrains"]},
            {"component": "Native lib", "kind": "non_maven"},
            {"component": "Play SDK", "kind": "maven", "variant": "play", "groups": ["com.google.mlkit"]},
            {"component": "kissfft", "kind": "native", "native_id": "kissfft"},
        ],
    }
    # good APK
    good = repo / "good.apk"
    with zipfile.ZipFile(good, "w") as z:
        z.writestr("assets/LICENSE", b"alpha-text")
        z.writestr("assets/licenses/NOTICE", b"beta-text")
        z.writestr("assets/other.txt", b"ignored")
    fails = check_apk(good, repo, mapping["assets"])
    if fails:
        print("FAIL self-test: good APK should pass:", fails); return 1
    # mismatch
    bad = repo / "bad.apk"
    with zipfile.ZipFile(bad, "w") as z:
        z.writestr("assets/LICENSE", b"WRONG")
        z.writestr("assets/licenses/NOTICE", b"beta-text")
        z.writestr("assets/licenses/EXTRA.txt", b"nope")
    fails = check_apk(bad, repo, mapping["assets"])
    if not any("DIFFERS" in f for f in fails) or not any("unexpected" in f for f in fails):
        print("FAIL self-test: bad APK should report differ + extra:", fails); return 1
    # report: mapped + unmapped
    tsv = repo / "licence-play.tsv"
    tsv.write_text(
        "module\tversion\tspdx\tverdict\tsource\n"
        "androidx.core:core\t1\tApache-2.0\tok\tx\n"
        "org.jetbrains.kotlin:kotlin-stdlib\t1\tApache-2.0\tok\tx\n"
        "com.google.mlkit:text-recognition\t1\tProprietary\tok-play-s7\tx\n"
        "native:kissfft\tfebd4cae\tBSD-3-Clause\tok\tNOTICE\n"
    )
    fails = check_report(tsv, mapping["notices"], "play")
    if fails:
        print("FAIL self-test: covered play report should pass:", fails); return 1
    tsv_bad = repo / "licence-bad.tsv"
    tsv_bad.write_text(
        "module\tversion\tspdx\tverdict\tsource\n"
        "androidx.core:core\t1\tApache-2.0\tok\tx\n"
        "com.example.unknown:lib\t1\tMIT\tok\tx\n"
    )
    fails = check_report(tsv_bad, mapping["notices"], "play")
    if not any("com.example.unknown:lib" in f for f in fails):
        print("FAIL self-test: unmapped module not reported:", fails); return 1
    if not any("Play SDK" in f for f in fails):
        print("FAIL self-test: missing play maven notice not reported:", fails); return 1
    # free variant must ignore play-only notices and not require Play SDK
    tsv_free = repo / "licence-free.tsv"
    tsv_free.write_text(
        "module\tversion\tspdx\tverdict\tsource\n"
        "androidx.core:core\t1\tApache-2.0\tok\tx\n"
        "native:kissfft\tfebd4cae\tBSD-3-Clause\tok\tNOTICE\n"
    )
    fails = check_report(tsv_free, mapping["notices"], "free")
    if fails:
        print("FAIL self-test: free report should ignore play-only notice:", fails); return 1
    # native row without a map entry fails
    tsv_nat_bad = repo / "licence-native-bad.tsv"
    tsv_nat_bad.write_text(
        "module\tversion\tspdx\tverdict\tsource\n"
        "androidx.core:core\t1\tApache-2.0\tok\tx\n"
        "native:missing-lib\t1\tMIT\tok\tNOTICE\n"
    )
    fails = check_report(tsv_nat_bad, mapping["notices"], "free")
    if not any("native:missing-lib" in f for f in fails):
        print("FAIL self-test: unmapped native module not reported:", fails); return 1
    print("check-l-g01 self-test: ok")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--self-test", action="store_true")
    ap.add_argument("--repo", type=Path, default=Path("."))
    ap.add_argument("--map", type=Path)
    ap.add_argument("--apk", action="append", default=[], type=Path)
    ap.add_argument("--variant", choices=["play", "free"])
    ap.add_argument("--report", type=Path)
    args = ap.parse_args()
    if args.self_test:
        return self_test()
    map_path = args.map or Path(__file__).with_name(MAP_NAME)
    data = load_map(map_path)
    repo = args.repo.resolve()
    fails: list[str] = []
    if not args.apk and not args.report and not (repo / "NOTICE").is_file():
        print(__doc__); return 2
    if not args.apk and not args.report:
        # NOTICE-only check (native licence texts).
        pass
    for apk in args.apk:
        if not apk.is_file():
            fails.append(f"{apk}: file not found")
            continue
        fails.extend(check_apk(apk, repo, data["assets"]))
    native_path = Path(__file__).with_name(NATIVE_LICENCES)
    if native_path.is_file():
        fails.extend(check_notice_native(repo / "NOTICE", native_path))
    if args.report:
        if not args.variant:
            print("check-l-g01: --report requires --variant"); return 2
        if not args.report.is_file():
            fails.append(f"{args.report}: file not found")
        else:
            fails.extend(check_report(args.report, data["notices"], args.variant))
    for f in fails:
        print("FAIL", f)
    print("check-l-g01:", "FAIL" if fails else "ok")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
