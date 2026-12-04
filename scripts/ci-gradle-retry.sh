#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Re-run a Gradle command when Maven Central answers 429.
#
# Gradle 9.9.2 does not retry HTTP 429. One response disables Maven Central
# for the rest of that process ("Repository MavenRepo is disabled due to
# earlier error"), so a single rate limit fails the build. A new process
# can resolve the same modules. Any other failure is returned immediately.
#
# Usage: scripts/ci-gradle-retry.sh ./gradlew --stacktrace assemblePlayRelease
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "usage: scripts/ci-gradle-retry.sh <gradle command...>" >&2
  exit 2
fi

max_attempts=4
attempt=1
log=$(mktemp)
trap 'rm -f "$log"' EXIT

while true; do
  set +e
  "$@" 2>&1 | tee "$log"
  code=${PIPESTATUS[0]}
  set -e
  if [[ $code -eq 0 ]]; then
    exit 0
  fi
  if ! grep -q 'status code 429' "$log"; then
    exit "$code"
  fi
  if [[ $attempt -ge $max_attempts ]]; then
    echo "Maven Central still returned 429 after ${attempt} attempts" >&2
    exit "$code"
  fi
  wait_s=$((attempt * 20))
  echo "Maven Central returned 429 (attempt ${attempt}/${max_attempts}); waiting ${wait_s}s before a new Gradle process" >&2
  attempt=$((attempt + 1))
  sleep "$wait_s"
done
