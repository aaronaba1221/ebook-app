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
  reflow)
    BOOKS="alice-epub2.epub,alice-epub3.epub,alice-html.html,alice-txt.txt,alice-md.md,alice-rtf.rtf"
    CHECKS="scroll,rotation,continue"
    ;;
  structured)
    BOOKS="alice-fb2.fb2,alice-docx.docx,alice-mobi.mobi,alice-azw3.azw3,alice-xps.xps"
    CHECKS="reopen"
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

adb install -r -t "$APK"
adb install -r -t "$TEST_APK"
# The first playback asks for notifications and that dialog covers the library.
adb shell pm grant app.ebook.reader.fdroid android.permission.POST_NOTIFICATIONS || true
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

set +e
adb shell am instrument -w \
  -e corpus /data/user/0/app.ebook.reader.fdroid/files/ebook-corpus \
  -e profile "$MODE" \
  -e books "$BOOKS" \
  -e checks "$CHECKS" \
  -e class app.ebook.reader.EmulatorCorpusSmoke \
  app.ebook.reader.fdroid.test/androidx.test.runner.AndroidJUnitRunner \
  | tee "$OUT/instrument.txt"
INSTRUMENT=${PIPESTATUS[0]}
set -e

adb logcat -d > "$OUT/logcat.txt" || true
mkdir -p "$OUT/device"
adb exec-out run-as app.ebook.reader.fdroid tar -C files/ebook-results -cf - . > "$OUT/device.tar" || true
if [ -s "$OUT/device.tar" ]; then
  tar -C "$OUT/device" -xf "$OUT/device.tar" || true
fi
adb pull /sdcard/window_dump.xml "$OUT/device/window_dump.xml" || true
# Per-book logcat is the slice the test left, plus the full buffer above.
if [ -f "$OUT/device/results.txt" ]; then
  cp "$OUT/device/results.txt" "$OUT/results.txt"
else
  echo "FORMAT unknown FAIL no results.txt" > "$OUT/results.txt"
fi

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
if ! grep -q "OK (" "$OUT/instrument.txt"; then
  echo "instrumentation did not report OK"
  exit 1
fi
exit "$INSTRUMENT"
