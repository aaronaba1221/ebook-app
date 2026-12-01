#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Dependency licence gate for the GPL-3.0-or-later app (Gauge, QA). Stdlib only, no Gradle plugin needed.

Reads the resolved runtime graph of one :app variant (from `./gradlew :app:dependencies --configuration <cfg>`),
finds each module's POM in the Gradle cache (following <parent> POMs), maps <licenses> to SPDX with
scripts/licence-policy.json, and fails on: deny-listed licences, unknown/missing licences, review-listed licences
(AGPL, EPL-2.0 without secondary licence, CC-*) unless excepted, and for free variants any forbidden Google/PDFium group.
Proprietary Google SDKs pass only in play variants (GPLv3 section 7 permission, draft).

Usage:
  ./gradlew -q :app:dependencies --configuration freeReleaseRuntimeClasspath > build/deps-free.txt
  scripts/licence-report.py --variant free --deps build/deps-free.txt --out build/licence-free.tsv
Exit codes: 0 ok, 1 policy failure, 2 usage/input error.
Native code that is not in the Maven graph is appended from scripts/native-licences.json
(sherpa-onnx static-link deps, Eigen, nlohmann/json). Tesseract/Leptonica/libpng/libjpeg remain
covered by NOTICE, packaged licence assets, and check-l-g01.py (they are not Maven modules).
"""
import argparse, json, os, re, sys, xml.etree.ElementTree as ET
from pathlib import Path

COORD = re.compile(r"[-\\+]--- ([\w.\-]+):([\w.\-]+):([^\s]+?)(?: -> ([^\s]+))?(?: \([c*n]\))?\s*$")

def parse_deps(text):
    mods = {}
    for line in text.splitlines():
        if "project :" in line:
            continue
        m = COORD.search(line)
        if not m:
            continue
        g, a, v, sel = m.groups()
        v = sel or v
        if v.startswith("{") or v == "":
            continue
        mods[f"{g}:{a}"] = v
    return mods

def find_pom(cache, g, a, v):
    d = cache / g / a / v
    if not d.is_dir():
        return None
    for p in d.glob(f"*/{a}-{v}.pom"):
        return p
    return None

def ns_strip(root):
    for el in root.iter():
        if "}" in el.tag:
            el.tag = el.tag.split("}", 1)[1]
    return root

def pom_licences(cache, g, a, v, depth=0):
    p = find_pom(cache, g, a, v)
    if p is None:
        return None, "pom-not-in-cache"
    try:
        root = ns_strip(ET.parse(p).getroot())
    except ET.ParseError:
        return None, "pom-parse-error"
    lic = [((l.findtext("name") or "").strip(), (l.findtext("url") or "").strip()) for l in root.findall("./licenses/license")]
    if lic:
        return lic, str(p)
    par = root.find("parent")
    if par is not None and depth < 6:
        pg, pa, pv = (par.findtext(x) for x in ("groupId", "artifactId", "version"))
        if pg and pa and pv:
            return pom_licences(cache, pg, pa, pv, depth + 1)
    return [], str(p)

def to_spdx(name, url, aliases):
    n = name.lower().strip()
    u = url.lower().strip()
    if n in aliases:
        return aliases[n]
    for k, s in aliases.items():
        if len(k) > 6 and (k in n or (("/" in k or "." in k) and k in u)):
            return s
    return f"UNKNOWN({name or url or 'empty'})"

def native_rows():
    path = Path(__file__).with_name("native-licences.json")
    data = json.loads(path.read_text())
    rows = []
    for c in data["components"]:
        rows.append((
            f"native:{c['id']}",
            str(c.get("version") or ""),
            c["spdx"],
            "ok",
            "native-licences.json / NOTICE",
        ))
    return rows

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--variant", required=True, choices=["free", "play"])
    ap.add_argument("--deps", required=True)
    ap.add_argument("--policy", default=str(Path(__file__).with_name("licence-policy.json")))
    ap.add_argument("--gradle-home", default=os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle")))
    ap.add_argument("--out")
    a = ap.parse_args()
    pol = json.load(open(a.policy))
    aliases = {k: v for k, v in pol["aliases"].items()}
    cache = Path(a.gradle_home) / "caches/modules-2/files-2.1"
    text = Path(a.deps).read_text()
    mods = parse_deps(text)
    if not mods:
        print("licence-report: no modules parsed from", a.deps, file=sys.stderr); return 2
    allow, review, deny = set(pol["allow"]), set(pol["review"]), set(pol["deny"])
    play_groups = pol["play_only_allow"]["groups"]
    free_forbidden = pol["free_forbidden_groups"]
    exc = {k: v for k, v in pol["exceptions"].items() if not k.startswith("_")}
    owner_accepted = pol.get("owner_accepted_modules") or {}
    if isinstance(owner_accepted, dict):
        owner_accepted = {k: v for k, v in owner_accepted.items() if not str(k).startswith("_")}
    else:
        owner_accepted = {}
    rows, fails, reviews = [], [], []
    for ga, v in sorted(mods.items()):
        g = ga.split(":")[0]
        if a.variant == "free" and any(g == f or g.startswith(f + ".") for f in free_forbidden):
            fails.append(f"{ga}:{v}  FORBIDDEN-IN-FREE (group {g})")
        if ga in exc:
            spdx, src, verdict = [exc[ga]["spdx"]], "exception: " + exc[ga]["reason"], None
        else:
            lic, src = pom_licences(cache, *ga.split(":"), v)
            spdx = [to_spdx(n, u, aliases) for n, u in (lic or [])] or ["UNKNOWN(no <licenses>)"]
        # A module offering several licences passes if ANY is allowed (dual licensing, e.g. EPL-2.0 OR GPL-2.0-CPE).
        is_play_sdk = any(g == pg or g.startswith(pg + ".") for pg in play_groups)
        if ga in owner_accepted:
            verdict = "ok-owner-accepted"
            src = "owner-accepted: " + str(owner_accepted[ga])
        elif any(s in allow for s in spdx):
            verdict = "ok"
        elif a.variant == "play" and is_play_sdk:
            verdict = "ok-play-s7"
        elif any(s in deny for s in spdx):
            verdict = "DENY"
        elif any(s in review for s in spdx):
            verdict = "REVIEW"
        else:
            verdict = "UNKNOWN"
        rows.append((ga, v, " OR ".join(spdx), verdict, src))
        if verdict in ("DENY", "UNKNOWN"):
            fails.append(f"{ga}:{v}  {verdict}  {' OR '.join(spdx)}")
        elif verdict == "REVIEW":
            reviews.append(f"{ga}:{v}  REVIEW  {' OR '.join(spdx)}")
    rows.extend(native_rows())
    if a.out:
        Path(a.out).parent.mkdir(parents=True, exist_ok=True)
        with open(a.out, "w") as f:
            f.write("module\tversion\tspdx\tverdict\tsource\n")
            for r in rows:
                f.write("\t".join(r) + "\n")
    counts = {}
    for r in rows:
        counts[r[3]] = counts.get(r[3], 0) + 1
    print(f"licence-report [{a.variant}]: {len(rows)} modules, " + ", ".join(f"{k}={v}" for k, v in sorted(counts.items())))
    for r in reviews:
        print("  " + r)
    for f_ in fails:
        print("  FAIL " + f_)
    # REVIEW fails too: AGPL/EPL/CC need a recorded exception in licence-policy.json before merge.
    return 1 if (fails or reviews) else 0

if __name__ == "__main__":
    sys.exit(main())
