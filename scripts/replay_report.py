#!/usr/bin/env python3
"""Turn a pasted Test log report into an adb reproduction script.

The report format is documented in docs/DEBUGGING.md. This stays offline:
it only reads the report text and prints shell commands.
"""
from __future__ import annotations

import sys


ACTIONS = {"tap", "arrow", "swipe", "scroll", "play", "pause", "prev", "next", "seek", "open"}


def number(text: str, key: str):
    token = f"{key}="
    start = text.find(token)
    if start < 0:
        return None
    digits = []
    for char in text[start + len(token) :]:
        if char.isdigit() or (char == "-" and not digits):
            digits.append(char)
        else:
            break
    return int("".join(digits)) if digits else None


def parse(report: str):
    steps = []
    for line in report.splitlines():
        if not line.startswith("#"):
            continue
        body = line.split(" ", 2)[-1]
        action = body.split(" ", 1)[0]
        if action not in ACTIONS:
            continue
        steps.append((action, number(body, "x"), number(body, "y"), body))
    return steps


def adb(steps) -> str:
    lines = ["# reproduced from a Test log report"]
    for action, x, y, detail in steps:
        if action == "tap":
            lines.append(f"adb shell input tap {x if x is not None else 540} {y if y is not None else 1200}")
        elif action == "arrow":
            forward = "delta=-1" not in detail and " back" not in detail
            lines.append("adb shell input tap 964 1064" if forward else "adb shell input tap 116 1064")
        elif action == "swipe":
            lines.append("adb shell input swipe 900 1200 200 1200 200")
        elif action == "scroll":
            lines.append("adb shell input swipe 540 1400 540 600 250")
        elif action in ("play", "pause"):
            lines.append("adb shell input tap 540 1736")
        elif action == "prev":
            lines.append("adb shell input tap 201 1736")
        elif action == "next":
            lines.append("adb shell input tap 879 1736")
        elif action == "open":
            lines.append("# open the book from the library")
            lines.append("adb shell input tap 138 391")
        elif action == "seek":
            lines.append("# seek " + detail[:80])
    return "\n".join(lines) + "\n"


def main() -> int:
    report = sys.stdin.read() if len(sys.argv) == 1 else open(sys.argv[1], encoding="utf-8").read()
    sys.stdout.write(adb(parse(report)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
