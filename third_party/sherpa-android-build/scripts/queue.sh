#!/usr/bin/env bash
# Resumable prototype run order (sequential). Skips steps whose output exists. Logs in logs/.
ROOT=$(cd "$(dirname "$0")/.." && pwd); cd "$ROOT"; export ROOT
wait_mem() { while [ "$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo)" -lt 1500 ]; do sleep 30; done; }
step() { local n=$1 done_file=$2; shift 2
  if [ -n "$done_file" ] && [ -e "$done_file" ]; then echo "[$(date +%T)] SKIP $n (done)" >> logs/queue.log; return 0; fi
  wait_mem; echo "[$(date +%T)] START $n" >> logs/queue.log
  if "$@" > "logs/$n.log" 2>&1; then echo "[$(date +%T)] OK $n" >> logs/queue.log; else echo "[$(date +%T)] FAIL $n" >> logs/queue.log; return 1; fi; }
W=$ROOT/work
while pgrep -f "build-ort.sh" >/dev/null; do sleep 20; done
step ort-arm64 "$W/ort-arm64-v8a-minimal/BUILD_SECONDS" scripts/build-ort.sh arm64-v8a minimal || exit 1
step sherpa-arm64 "$W/sherpa-arm64-v8a-minimal/BUILD_SECONDS" scripts/build-sherpa.sh arm64-v8a minimal || exit 1
step collect-arm64 "" scripts/collect.sh arm64-v8a minimal
step ort-x86_64 "$W/ort-x86_64-minimal/BUILD_SECONDS" scripts/build-ort.sh x86_64 minimal || exit 1
step sherpa-x86_64 "$W/sherpa-x86_64-minimal/BUILD_SECONDS" scripts/build-sherpa.sh x86_64 minimal || exit 1
step collect-x86_64 "" scripts/collect.sh x86_64 minimal
step repro-arm64 "" scripts/repro-check.sh arm64-v8a minimal
echo "[$(date +%T)] QUEUE DONE" >> logs/queue.log
