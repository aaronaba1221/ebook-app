# Ebook Reader

Kotlin and Jetpack Compose Android ebook reader. Readium 3.4.0 opens reflowable books. PDF and DjVu use the fixed-page viewer. `play` and `free` are the two product flavours.

## Modules

- `:app` — single activity, `play` and `free` flavours, QA Test session (`QaRuntime`, `QaSessionLog`, `QaMarkChip`, `QaStepList`).
- `:feature:reader` — `ReaderSession`, `SpeechController`, Readium host, word tap, highlights, navigation arrows.
- `:feature:player` — read-aloud session, utterance plan, media playback.
- `:feature:library` — shelf.
- `:core:model` — `Book`, `Locator`, narration gate.
- `:core:text` — sentence splitting and the display-to-spoken offset map.
- `:core:formats` — import and conversion for every supported format, PDF text boxes, page speech.
- `:tts` — cloned-voice and system engines, highlight sync. Native sherpa-onnx is `:tts:sherpa-native` (do not edit it).
- `:ui:theme` — page colours and highlight style.
- `:ocr` — on-device text recognition (git submodule). Play uses ML Kit. Free does not.
- `:ebookcodecs` — Kindle and DjVu native hooks.

## Pipelines

Reader: import (`EbookImporter`) writes a reading copy. `ReaderRoute` sends reflowable formats to Readium and fixed pages to the page viewer. `ReaderSession` owns the locator, Play, and page turns. Scroll is the default for reflowable text. Paged is the default for fixed pages, and for a saved Paged choice.

TTS: `ReadAloudTextRequests` builds utterances with `SpokenDisplayMap` (normalise, expand short abbreviations and 1–3 digit numbers, map offsets both ways). `SpeechController` starts speech. The player highlights the spoken word. A tap calls `tapWord` and starts at that word. Play after a turn starts at the top of the page now on screen.

OCR: a PDF text layer is used when it is real text. Scans go to `:ocr`. The free flavour has no ML Kit and no Pdfium.

## Tests

Unit tests live in each module’s `src/test`. CI runs `./gradlew test` (JVM and Robolectric-free unit tests; no device). Do not add instrumented tests for these rules.

`scripts/smoke` runs only the standing-rule and mapping tests and prints `SMOKE PASS` or `SMOKE FAIL (<n> failed)`. Gradle’s log is `build/smoke/smoke.log`.

## Repo rules

- `Signed-off-by:` on every commit (DCO).
- Do not edit `.github/workflows/`, `third_party/`, `tts/sherpa-native/`, `SHA256SUMS`, or `LICENSE`.
- Dependencies stay free and open source. No GPL-incompatible or proprietary libraries.
- One concern per pull request. Do not merge it.
- No device testing. An emulator is the only device stand-in, and this pipeline does not need one.
- Do not weaken or delete an existing test. Do not change what the reader shows in order to make a test pass.

## End-of-task handoff note

- What changed:
- Tests run and results:
- Known gaps:
- Next steps:
