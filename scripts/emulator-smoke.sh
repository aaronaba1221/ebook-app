#!/usr/bin/env bash
# Install the fdroid debug APK and run EmulatorCorpusSmoke on the booted emulator.
# Always leaves logcat, screenshots, a JUnit report and the APK under emulator-results/.
set -euo pipefail
PROFILE="${1:-phone}"
SHARD="${2:-all}"
case "$PROFILE" in
  *tablet*) MODE=tablet ;;
  *) MODE=phone ;;
esac
case "$SHARD" in
  reflow-a)
    BOOKS="alice-epub2.epub,alice-epub3.epub"
    ;;
  reflow-b)
    BOOKS="alice-html.html,alice-txt.txt"
    ;;
  reflow-c)
    BOOKS="alice-md.md,alice-rtf.rtf"
    ;;
  books-a)
    BOOKS="alice-fb2.fb2,alice-docx.docx"
    ;;
  books-b)
    BOOKS="alice-mobi.mobi,alice-azw3.azw3,alice-xps.xps"
    ;;
  pages)
    BOOKS="alice-text.pdf,alice-scan-text.pdf,alice-image-only.pdf,alice-scan.jpg,alice-djvu.djvu,alice-cbz.cbz,alice-cbr.cbr"
    CHECKS="tap"
    ;;
  *)
    BOOKS=""
    CHECKS="scroll,rotation,continue,reopen,tap"
    ;;
esac
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/emulator-results/${PROFILE}-${SHARD}"
mkdir -p "$OUT"
# A cancelled or failed job used to die before logcat was copied.
dump_logs() {
  timeout -k 10 40 adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
}
trap dump_logs EXIT
APK="$ROOT/app/build/outputs/apk/free/debug/app-free-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/free/debug/app-free-debug-androidTest.apk"
cp "$APK" "$TEST_APK" "$OUT/" || true

adb wait-for-device
adb shell getprop sys.boot_completed | grep -q 1

# The cached AVD still has these packages from an older debug key. install -r
# then dies with INSTALL_FAILED_UPDATE_INCOMPATIBLE and the shard writes no log.
adb uninstall app.ebook.reader.fdroid >/dev/null 2>&1 || true
adb uninstall app.ebook.reader.fdroid.test >/dev/null 2>&1 || true

# google_apis images ship one of these engines. Highlight sync is the target, not a cloned voice.
if adb shell pm path com.google.android.tts 2>/dev/null | grep -q package; then
  adb shell settings put secure tts_default_synth com.google.android.tts
elif adb shell pm path com.android.tts 2>/dev/null | grep -q package; then
  adb shell settings put secure tts_default_synth com.android.tts
fi
adb shell settings get secure tts_default_synth | tee "$OUT/tts-engine.txt"
# Record the preferred engine, then leave it alone. The query below is the one
# Settings > Text-to-speech uses (MATCH_DEFAULT_ONLY).
SAVED_TTS="$(cat "$OUT/tts-engine.txt")"

adb install -r -t "$APK"
adb install -r -t "$TEST_APK"
# The first playback asks for notifications and that dialog covers the library.
adb shell pm grant app.ebook.reader.fdroid android.permission.POST_NOTIFICATIONS || true
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
# API 35 blocks adb push onto /sdcard. The debug app can read its own files dir,
# and shell can write /data/local/tmp for screenshots and the report.
adb shell run-as app.ebook.reader.fdroid mkdir -p files/ebook-corpus
adb shell mkdir -p /data/local/tmp/ebook-results
for book in "$ROOT/emulator-corpus/books/"*; do
  name="$(basename "$book")"
  adb push "$book" "/data/local/tmp/$name"
  adb shell run-as app.ebook.reader.fdroid cp "/data/local/tmp/$name" "files/ebook-corpus/$name"
done
adb shell run-as app.ebook.reader.fdroid ls files/ebook-corpus

idle_launcher() {
  adb shell input keyevent KEYCODE_HOME || true
  sleep 1
  timeout -k 5 12 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  python3 - << 'PY' || true
import re, subprocess, sys
try:
    xml = subprocess.check_output(["adb", "shell", "cat", "/sdcard/ui.xml"], text=True, errors="replace")
except Exception:
    sys.exit(0)
if "responding" not in xml:
    sys.exit(0)
for label in ("Wait", "Close app"):
    match = re.search(rf'text="{label}"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if match is None:
        match = re.search(rf'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*text="{label}"', xml)
    if match:
        x = (int(match.group(1)) + int(match.group(3))) // 2
        y = (int(match.group(2)) + int(match.group(4))) // 2
        subprocess.check_call(["adb", "shell", "input", "tap", str(x), str(y)])
        break
PY
}

ensure_adb() {
  # A wedged transport makes the next shell call sit until the job cap.
  # SIGKILL follows SIGTERM: adb ignores the first signal and the pipe stays open.
  # After a rotation the emulator can take a minute to accept shell again.
  timeout -k 5 20 adb reconnect offline >/dev/null 2>&1 || true
  timeout -k 5 60 adb wait-for-device || true
  if ! timeout -k 5 15 adb shell echo adb-ok >/dev/null 2>&1; then
    timeout -k 5 15 adb kill-server >/dev/null 2>&1 || true
    timeout -k 5 20 adb start-server >/dev/null 2>&1 || true
    timeout -k 5 20 adb reconnect offline >/dev/null 2>&1 || true
    timeout -k 5 90 adb wait-for-device || true
  fi
}

run_book() {
  local book="$1"
  local checks="${2:-none}"
  if [ -z "$checks" ]; then checks=none; fi
  local limit=90
  if [ "$checks" = "continue" ]; then limit=150; fi
  if [ "$checks" = "rotation" ]; then limit=120; fi
  echo "=== $book checks=$checks ===" | tee -a "$OUT/instrument.txt"
  timeout -k 5 20 adb shell am force-stop app.ebook.reader.fdroid >/dev/null 2>&1 || true
  idle_launcher
  set +e
  timeout -k 15 "$limit" adb shell am instrument -w \
    -e corpus /data/user/0/app.ebook.reader.fdroid/files/ebook-corpus \
    -e profile "$MODE" \
    -e book "$book" \
    -e checks "$checks" \
    -e class app.ebook.reader.EmulatorCorpusSmoke \
    app.ebook.reader.fdroid.test/androidx.test.runner.AndroidJUnitRunner \
    | tee -a "$OUT/instrument.txt"
  local code=${PIPESTATUS[0]}
  set -e
  mkdir -p "$OUT/device"
  local before=0
  if [ -f "$OUT/results.txt" ]; then before=$(wc -l < "$OUT/results.txt"); fi
  # The device file is only this book. A missing file prints "cat:" on the
  # same stream, and a stale file is the previous book. Keep neither.
  # CHECK lines do not repeat the book name, so keep them when the FORMAT line matches.
  pull_book() {
    timeout -k 5 20 adb exec-out run-as app.ebook.reader.fdroid cat files/ebook-results/results.txt 2>/dev/null \
      | grep -E '^(FORMAT|CHECK) ' || true
  }
  local pulled
  pulled=$(pull_book)
  if ! grep -q "^FORMAT $book " <<< "$pulled"; then
    sleep 2
    pulled=$(pull_book)
  fi
  if grep -q "^FORMAT $book " <<< "$pulled"; then
    printf '%s\n' "$pulled" >> "$OUT/results.txt"
  fi
  local fresh=""
  if [ -f "$OUT/results.txt" ]; then fresh=$(tail -n +"$((before + 1))" "$OUT/results.txt"); fi
  if ! grep -q "$book" <<< "$fresh"; then
    echo "FORMAT $book FAIL instrument code=$code checks=$checks" >> "$OUT/results.txt"
  fi
  # 124 is timeout, 255 and 137 are a dead adb. Reconnect before the next book.
  if [ "$code" = "124" ] || [ "$code" = "255" ] || [ "$code" = "137" ]; then
    echo "adb reconnect after $book code=$code" | tee -a "$OUT/instrument.txt"
    ensure_adb
  fi
}

: > "$OUT/results.txt"
IFS=',' read -r -a BOOK_LIST <<< "$BOOKS"
for book in "${BOOK_LIST[@]}"; do
  checks=""
  case "$book" in
    alice-epub3.epub) checks="scroll" ;;
    alice-text.pdf) checks="tap" ;;
    alice-fb2.fb2|alice-xps.xps) checks="reopen" ;;
  esac
  run_book "$book" "$checks"
done
if [ "$SHARD" = "reflow-a" ]; then
  run_book alice-epub3.epub rotation
  run_book alice-epub3.epub continue
fi

# One retry for books whose instrument never returned. Assertion failures stay.
if grep -q "FAIL instrument" "$OUT/results.txt"; then
  echo "=== retry shard once after adb reconnect ===" | tee -a "$OUT/instrument.txt"
  ensure_adb
  mapfile -t RETRY < <(grep "FAIL instrument" "$OUT/results.txt" || true)
  grep -v "FAIL instrument" "$OUT/results.txt" > "$OUT/results.keep" || true
  mv "$OUT/results.keep" "$OUT/results.txt"
  for line in "${RETRY[@]}"; do
    book=$(awk '{print $2}' <<< "$line")
    checks=$(sed -n 's/.* checks=\([^ ]*\).*/\1/p' <<< "$line")
    if [ -z "$checks" ]; then checks=none; fi
    run_book "$book" "$checks"
  done
fi

# The cloned-voice engine must show up as a preferred-engine candidate.
# Do not write tts_default_synth; SAVED_TTS is only a record of what was already set.
timeout -k 5 20 adb shell cmd package query-services \
  -a android.intent.action.TTS_SERVICE \
  -c android.intent.category.DEFAULT | tee "$OUT/tts-services.txt" || true
if grep -q "app.ebook.tts.service.ClonedVoiceTtsService" "$OUT/tts-services.txt"; then
  echo "CHECK tts-engine PASS default-query service=app.ebook.tts.service.ClonedVoiceTtsService kept=${SAVED_TTS}" >> "$OUT/results.txt"
else
  echo "CHECK tts-engine FAIL default-query missing ClonedVoiceTtsService kept=${SAVED_TTS}" >> "$OUT/results.txt"
fi
# Cheap extra: list engines if the device has a tts command. Ignore a missing command.
if timeout -k 5 15 adb shell cmd tts engines >/dev/null 2>&1; then
  timeout -k 5 15 adb shell cmd tts engines | tee "$OUT/tts-engine-list.txt" || true
  if grep -q "ClonedVoiceTtsService" "$OUT/tts-engine-list.txt"; then
    echo "CHECK tts-engine-list PASS" >> "$OUT/results.txt"
  else
    echo "CHECK tts-engine-list FAIL" >> "$OUT/results.txt"
  fi
fi

timeout -k 10 40 adb logcat -d > "$OUT/logcat.txt" || true
mkdir -p "$OUT/device"
timeout -k 10 40 adb exec-out run-as app.ebook.reader.fdroid tar -C files/ebook-results -cf - . > "$OUT/device.tar" || true
if [ -s "$OUT/device.tar" ]; then
  tar -C "$OUT/device" -xf "$OUT/device.tar" || true
fi
# results.txt is the per-book log appended above. The device file is only the last book.

python3 - "$OUT" << 'PY'
import pathlib, sys
from xml.sax.saxutils import escape
out = pathlib.Path(sys.argv[1])
text = (out / "results.txt").read_text(encoding="utf-8", errors="replace")
rows = [line for line in text.splitlines() if line.strip()]
failures = [line for line in rows if " FAIL" in line]
cases = []
for line in rows:
    name = line.split()[1] if len(line.split()) > 1 else "row"
    safe = escape(line)
    if " FAIL" in line:
        cases.append(f'<testcase name="{escape(name)}"><failure message="{safe}"/></testcase>')
    else:
        cases.append(f'<testcase name="{escape(name)}"/>')
body = "\n".join(cases) or '<testcase name="missing"><failure message="no rows"/></testcase>'
report_xml = (
    '<?xml version="1.0" encoding="UTF-8"?>\n'
    f'<testsuite name="EmulatorCorpusSmoke" tests="{max(len(rows), 1)}" failures="{len(failures) or (0 if rows else 1)}">\n'
    f'{body}\n</testsuite>\n'
)
(out / "junit.xml").write_text(report_xml, encoding="utf-8")
html = "<html><body><h1>Emulator corpus</h1><pre>\n" + escape(text) + "\n</pre></body></html>\n"
(out / "report.html").write_text(html, encoding="utf-8")
PY

if grep -E "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q .; then
  if grep -A 2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "app.ebook.reader.fdroid"; then
    echo "FATAL EXCEPTION in app.ebook.reader.fdroid"
    exit 1
  fi
fi
if grep -q "ANR in app.ebook.reader.fdroid" "$OUT/logcat.txt"; then
  echo "ANR in app.ebook.reader.fdroid"
  exit 1
fi
if grep -q " FAIL" "$OUT/results.txt"; then
  echo "smoke failed"
  exit 1
fi
exit 0
