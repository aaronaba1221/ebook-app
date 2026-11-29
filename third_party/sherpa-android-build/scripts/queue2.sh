#!/usr/bin/env bash
# Nov 29: rebuild ORT with the git-info fix, then repro checks for both ABIs (sequential, <=2 jobs).
ROOT=$(cd "$(dirname "$0")/.." && pwd); cd "$ROOT"; export ROOT JOBS=2
step() { local n=$1; shift; echo "[$(date +%T)] START $n" >> logs/queue2.log
  if "$@" > "logs/$n.log" 2>&1; then echo "[$(date +%T)] OK $n" >> logs/queue2.log; else echo "[$(date +%T)] FAIL $n" >> logs/queue2.log; return 1; fi; }
step ort-arm64-A scripts/build-ort.sh arm64-v8a minimal && step sherpa-arm64-A scripts/build-sherpa.sh arm64-v8a minimal && step collect-arm64-A scripts/collect.sh arm64-v8a minimal && step repro-arm64 scripts/repro-check.sh arm64-v8a minimal
step ort-x86_64-A scripts/build-ort.sh x86_64 minimal && step sherpa-x86_64-A scripts/build-sherpa.sh x86_64 minimal && step collect-x86_64-A scripts/collect.sh x86_64 minimal && step repro-x86_64 scripts/repro-check.sh x86_64 minimal
step ort-host scripts/build-ort.sh host minimal
echo "[$(date +%T)] QUEUE2 DONE" >> logs/queue2.log
