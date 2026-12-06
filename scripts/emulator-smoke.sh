#!/usr/bin/env bash
# Install the fdroid debug APK and run EmulatorCorpusSmoke on the booted emulator.
# Always leaves logcat, screenshots, a JUnit report and the APK under emulator-results/.
set -u
PROFILE="${1:-phone}"
case "$PROFILE" in
  *tablet*) MODE=tablet ;;
  *) MODE=phone ;;
esac
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/emulator-results/$PROFILE"
mkdir -p "$OUT"
APK="$ROOT/app/build/outputs/apk/free/debug/app-free-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/free/debug/app-free-debug-androidTest.apk"
cp "$APK" "$TEST_APK" "$OUT/" || true

adb wait-for-device
adb shell getprop sys.boot_completed | grep -q 1

# google_apis images ship one of these engines. Highlight sync is the target, not a cloned voice.
if adb shell pm path com.google.android.tts 2>/dev/null | grep -q package; then
  adb shell settings put secure tts_default_synth com.google.android.tts
elif adb shell pm path com.android.tts 2>/dev/null | grep -q package; then
  adb shell settings put secure tts_default_synth com.android.tts
fi
adb shell settings get secure tts_default_synth | tee "$OUT/tts-engine.txt"

adb shell mkdir -p /sdcard/ebook-corpus /sdcard/ebook-results
adb push "$ROOT/emulator-corpus/books/." /sdcard/ebook-corpus/
adb install -r -t "$APK"
adb install -r -t "$TEST_APK"

set +e
adb shell am instrument -w \
  -e corpus /sdcard/ebook-corpus \
  -e profile "$MODE" \
  -e class app.ebook.reader.EmulatorCorpusSmoke \
  app.ebook.reader.fdroid.test/androidx.test.runner.AndroidJUnitRunner \
  | tee "$OUT/instrument.txt"
INSTRUMENT=${PIPESTATUS[0]}
set -e

adb logcat -d > "$OUT/logcat.txt" || true
adb pull /sdcard/ebook-results "$OUT/device" || true
# Per-book logcat is the slice the test left, plus the full buffer above.
if [ -f "$OUT/device/results.txt" ]; then
  cp "$OUT/device/results.txt" "$OUT/results.txt"
else
  echo "FORMAT unknown FAIL no results.txt" > "$OUT/results.txt"
fi

python3 - "$OUT" << 'PY'
import pathlib, sys, xml.sax.saxutils
out = pathlib.Path(sys.argv[1])
text = (out / "results.txt").read_text(encoding="utf-8", errors="replace")
rows = [line for line in text.splitlines() if line.strip()]
failures = [line for line in rows if " FAIL" in line]
cases = []
for line in rows:
    name = line.split()[1] if len(line.split()) > 1 else "row"
    safe = xml.sax.saxutils.escape(line)
    if " FAIL" in line:
        cases.append(f'<testcase name="{xml.sax.saxutils.escape(name)}"><failure message="{safe}"/></testcase>')
    else:
        cases.append(f'<testcase name="{xml.sax.saxutils.escape(name)}"/>')
body = "\n".join(cases) or '<testcase name="missing"><failure message="no rows"/></testcase>'
xml = (
    '<?xml version="1.0" encoding="UTF-8"?>\n'
    f'<testsuite name="EmulatorCorpusSmoke" tests="{max(len(rows), 1)}" failures="{len(failures) or (0 if rows else 1)}">\n'
    f'{body}\n</testsuite>\n'
)
(out / "junit.xml").write_text(xml, encoding="utf-8")
html = "<html><body><h1>Emulator corpus</h1><pre>\n" + xml.sax.saxutils.escape(text) + "\n</pre></body></html>\n"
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
if ! grep -q "OK (" "$OUT/instrument.txt"; then
  echo "instrumentation did not report OK"
  exit 1
fi
exit "$INSTRUMENT"
