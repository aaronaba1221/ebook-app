# ADR 0001: Two `SpeakableTextNormalizer`s (`:core:text` and `:ocr`)

- Status: accepted (interim), 2026-11-27 (America/New_York)
- Deciders: Jojo (lead), with Lens (`:ocr`) to confirm the later unification
- Raised by: Gauge's scaffold review (P3)

## Context

Two types share the name `SpeakableTextNormalizer`:

| | `app.ebook.core.text.SpeakableTextNormalizer` | `app.ebook.ocr.text.SpeakableTextNormalizer` |
|---|---|---|
| Module | `:core:text` (plain Kotlin/JVM, app repo) | `:ocr` (Lens's repo, git submodule) |
| Kind | `interface` (+ `BasicSpeakableTextNormalizer`, version 1) | `object` with helpers (`cleanToken`, `joinTokens`, `needsSpace`, ...) |
| Job | Book text -> speakable text for TTS, with a `NormalizedText` offset map back to the source | Joins OCR tokens into readable/speakable text, with its own text map (`OcrTextMap`) back to OCR word boxes |
| Offsets | UTF-16, half-open, voice-package spec v1 | OCR word/line boxes and character offsets in the assembled page text |

They live in different packages, so nothing clashes at compile time, but the shared name is confusing and the two offset
maps solve the same problem (keeping a position in transformed text tied to its source) in two ways.

## Decision

- Keep both for now. `:core:text` owns TTS normalisation. `:ocr` keeps its token joiner, because `:ocr` is Lens's
  repository and must not depend on app modules.
- In new app code, import with an alias (`import app.ebook.ocr.text.SpeakableTextNormalizer as OcrTokenJoiner`) when both
  are in scope.
- The read-aloud pipeline goes in one direction: OCR page text (`:ocr`, offsets into the assembled page) -> book text ->
  `:core:text` normalisation (offsets into book text) -> TTS. Each step keeps its own map. Highlighting composes the maps.

## Plan (later, not scheduled)

1. Extract a small, dependency-free offset-mapping type (half-open UTF-16 ranges, compose/invert, versioned) into a
   module both repos can use: either a tiny published library or a `:text-offsets` module inside the ocr repo that the
   app also consumes.
2. Make `NormalizedText` (`:core:text`) and `OcrTextMap` (`:ocr`) both build on that type, and add a round-trip property
   test (source -> transformed -> source) for each.
3. Rename `:ocr`'s object to `OcrTokenJoiner` (Lens's call) so only one type is called `SpeakableTextNormalizer`.

## Consequences

- Short term: two offset-map implementations to test. The `:core:text` one has unit tests (`SpeakableTextNormalizerTest`).
- The voice-package spec's `textHash` + `normalizerVersion` refer to the `:core:text` normaliser only.
