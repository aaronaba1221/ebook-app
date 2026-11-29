#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fail if any Android lint XML report has an Error or Fatal issue (Gauge, QA, 2026-11-29).

:app now also sets lint { abortOnError = true }. This script remains the belt-and-suspenders CI lint
gate so Error/Fatal issues in any module's lint-results XML still fail the job. Warnings are listed, never fatal.

Usage: scripts/check-lint-results.py [report.xml ...]   (default: **/build/reports/lint-results-*.xml)
Exit: 0 no errors, 1 errors found, 2 no reports found.
"""
import collections
import glob
import sys
import xml.etree.ElementTree as ET

paths = sys.argv[1:] or sorted(p for p in glob.glob("**/build/reports/lint-results-*.xml", recursive=True))
if not paths:
    print("check-lint-results: no lint-results-*.xml found (run the lint tasks first)")
    sys.exit(2)
rc = 0
for p in paths:
    issues = list(ET.parse(p).getroot().iter("issue"))
    sev = collections.Counter(i.get("severity") for i in issues)
    errs = [i for i in issues if i.get("severity") in ("Error", "Fatal")]
    warn_ids = collections.Counter(i.get("id") for i in issues if i.get("severity") == "Warning")
    print(f"{p}: errors={len(errs)} warnings={sev.get('Warning', 0)}"
          + (f" ({', '.join(f'{k} x{v}' for k, v in sorted(warn_ids.items()))})" if warn_ids else ""))
    for i in errs:
        loc = i.find("location")
        where = f"{loc.get('file')}:{loc.get('line', '?')}" if loc is not None else "?"
        print(f"  {i.get('severity').upper()} {i.get('id')}: {i.get('message')} [{where}]")
    if errs:
        rc = 1
print("check-lint-results:", "FAIL" if rc else "ok", f"({len(paths)} reports)")
sys.exit(rc)
