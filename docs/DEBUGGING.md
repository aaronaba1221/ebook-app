# Debugging the reader

The test log stays on the device. Nothing in this workflow uploads a report.

## What is recorded

Every reader and library action is a line with an expected outcome and an actual outcome:

- `OK` when they match (same `offset N`, or the same `page N`).
- `MISMATCH` when they differ, or when the actual result does not arrive within 3 seconds.
- `ERROR` for a failed PDF render, a main-thread stall, or an uncaught exception.

Crashes, native crashes, ANRs, and low-memory kills seen in `ApplicationExitInfo` are written on the next launch. A main-thread watchdog adds an `anr` error if the main thread does not run for 5 seconds.

Snippets are at most 40 characters. The log does not store a book body, an account, or a token.

Mismatches and errors are also written to logcat with the tag `EbookTts`:

```
adb logcat -s EbookTts
```

That works over USB or wireless debugging.

## Read a report

Settings, About, Test log. The reader also has a Report button. Copy puts the text on the clipboard. Save writes `ebook-test-log.txt` to Downloads on Android 10 and newer. Share sends the same text to another app on the device.

Tap the version line seven times to show the debug overlay switch. The overlay shows the session id, playhead offset, layout, last tap, and the last PDF render. It is off until that switch is turned on.

The header includes `version`, `commit` (the build's git sha), and `mapping` (the R8 mapping id, `none` unless the build was made with `-PmappingId=...`).

## Report shape

```
TEST LOG 1
version: 0.2.0 (184)
commit: fea6561
mapping: none
device: Pixel 6
android: 14
tts: CLONED
book: EPUB href=spine/0.xhtml offset=152 mode=SCROLL
settings: highlight=pill layout=SCROLL session=ab12cd34
note: tap missed
---
#3 1000 tap word=third expected=start at offset 152 actual=started at offset 152 OK
#4 1100 arrow delta=1 expected=page 2 actual=page 1 MISMATCH
---
CRASH 1200 main
java.lang.IllegalStateException: boom
    at app.ebook.tts.playback.LookaheadSynthesisQueue.enqueue
---
```

Lines that start with `#` are events. `x=` and `y=` are tap coordinates when the reader recorded them.

## Replay on an emulator

```
python3 scripts/replay_report.py report.txt
```

The script prints `adb shell input` commands for tap, arrow, swipe, scroll, play, pause, previous, next, and open. Run them against a booted emulator that already has the book open, or pipe them to a shell.

## Retrace a crash

Match the report's `mapping:` id to the mapping file from that release build (`app/build/outputs/mapping/freeRelease/mapping.txt` or the CI `reports` artifact), then:

```
python3 scripts/retrace_report.py report.txt path/to/mapping.txt
```

Set `ANDROID_HOME` so the script can find `retrace`, or set `RETRACE` to the tool. The script prints the raw stack if retrace is not available.
