# Ebook Reader (working title)

Kotlin/Compose ebook reader with read-aloud in the owner's own voice and OCR for scanned pages.
GPL-3.0-or-later (+ draft GPLv3 section 7 permission for ML Kit, see `LICENSE`). Ships as two flavors:

| Flavor | Store | OCR | PDF text layer | Crash reporting |
|---|---|---|---|---|
| `play` | Google Play | ML Kit v2 (bundled) + Tesseract | PdfiumAndroid 2.0.3 | opt-in Crashlytics hook, **stubbed** |
| `free` | F-Droid | Tesseract only | PdfRenderer -> OCR (Lens, pending in `ocr`) | none |

## Modules

    :app                 single activity, flavors play|free, settings shell, notices screen, F-Droid gate task
    :core:model          plain Kotlin/JVM: Book, BookFormat, ReadingLocator (Readium Locator JSON), TextRange (UTF-16, half-open)
    :core:text           plain Kotlin/JVM: SpeakableTextNormalizer + NormalizedText offset map, SentenceSegmenter
    :feature:library     library screen (stub)
    :feature:reader      reader screen (stub; Readium 3.4.0 later)
    :feature:player      player screen (stub; Media3 MediaSessionService later)
    :tts                 SpeechEngine API, registry, word-timing fallback; engines: OwnerVoice (sherpa-onnx, stub),
                         Kokoro (stub), System TextToSpeech (onRangeStart)
    :ui:theme            Pixel's 6 art themes (assets/themes/<slug>), TonalSpot M3 schemes, theme picker grid
    :ocr                 git submodule ./ocr (Lens's repo), flavors play|free
    :tesseract4android   ocr/native/tesseract4android, builds the nested submodule from source with the NDK

## Toolchain (verified on the box, 2026-11-27)

Gradle 9.9.2 (wrapper) / AGP 9.5.3 (built-in Kotlin) / Kotlin 2.4.21 / JDK 21 (OpenJDK 21.0.13) / NDK r27d 27.3.13750724 /
CMake 3.31.6 / compileSdk 37 (37.2 for our modules; see gradle/libs.versions.toml for why) / targetSdk 36 / minSdk 26.

## Build

    git submodule update --init --recursive
    ./gradlew assemblePlayDebug assembleFreeDebug testPlayDebugUnitTest testFreeDebugUnitTest
    ./gradlew checkFreeClasspath        # F-Droid gate on the resolved graph (gms, firebase, mlkit, io.legere, *pdfium*)
    scripts/check-free-apk.sh           # same gate on the built free APK (dex classes + native libs)
    scripts/check-16kb.sh               # 16 KB page-size alignment (zip + ELF LOAD segments, 64-bit ABIs)
    scripts/check-dco.sh                # every commit signed off

Dev shortcut: `-Pocr.abis=arm64-v8a` builds Tesseract for one ABI only.
Dependency verification: `gradle/verification-metadata.xml` (sha256). After changing dependencies:
`./gradlew --write-verification-metadata sha256 assemblePlayDebug assembleFreeDebug testPlayDebugUnitTest testFreeDebugUnitTest checkFreeClasspath`.
