#!/usr/bin/env python3
"""Pull CRASH stacks out of a Test log and retrace them with R8.

Usage:
  python3 scripts/retrace_report.py report.txt path/to/mapping.txt

The mapping id printed in the report header (mapping: ...) is the id to match
against the mapping file you pass here. This script does not upload anything.
It shells out to the SDK retrace tool when RETRACE or ANDROID_HOME is set.
Without retrace, it still prints the raw stacks and the mapping id.
"""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
from pathlib import Path


def mapping_id(report: str) -> str:
    for line in report.splitlines():
        if line.startswith("mapping:"):
            return line.split(":", 1)[1].strip()
    return "none"


def crashes(report: str) -> str:
    blocks = []
    capture = False
    current = []
    for line in report.splitlines():
        if line.startswith("CRASH "):
            if current:
                blocks.append("\n".join(current))
            current = [line]
            capture = True
            continue
        if line.strip() == "---":
            if current:
                blocks.append("\n".join(current))
            current = []
            capture = False
            continue
        if capture:
            current.append(line)
    if current:
        blocks.append("\n".join(current))
    return "\n\n".join(blocks) + ("\n" if blocks else "")


def retrace_bin() -> str | None:
    if os.environ.get("RETRACE"):
        return os.environ["RETRACE"]
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        return None
    found = sorted(Path(home).glob("cmdline-tools/*/bin/retrace"))
    return str(found[-1]) if found else shutil.which("retrace")


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: retrace_report.py report.txt [mapping.txt]", file=sys.stderr)
        return 2
    report = Path(sys.argv[1]).read_text(encoding="utf-8")
    print(f"mapping id: {mapping_id(report)}")
    stacks = crashes(report)
    if not stacks.strip():
        print("no CRASH blocks")
        return 0
    mapping = sys.argv[2] if len(sys.argv) > 2 else None
    tool = retrace_bin()
    if mapping and tool and Path(tool).exists() and Path(mapping).is_file():
        result = subprocess.run([tool, mapping], input=stacks, text=True, capture_output=True)
        sys.stdout.write(result.stdout or stacks)
        if result.returncode != 0 and result.stderr:
            print(result.stderr, file=sys.stderr)
        return result.returncode
    print("retrace tool or mapping file not used; raw stacks follow")
    sys.stdout.write(stacks)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
