# Ebook Reader (working title)

Kotlin/Compose ebook reader with read-aloud in the owner's own voice and OCR for scanned pages.
GPL-3.0-or-later (+ GPLv3 section 7 permission for ML Kit, see `LICENSE` and `ocr/docs/GPL_EXCEPTION.md`). Ships as two flavors:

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
    :feature:player      player screen (stub); Media3 MediaSessionService skeleton (see docs/read-aloud/DESIGN.md)
    :tts                 SpeechEngine API, registry, phoneme-weighted word timing, synthesis queue,
                         TextToSpeechService stub; engines: OwnerVoice (sherpa-onnx, candidate),
                         Kokoro (stub), System TextToSpeech (onRangeStart)
    :tts:sherpa-native   sherpa-onnx v2.0.3 Tts.kt + from-source JNI / ORT 1.28.0 (arm64-v8a, x86_64);
                         see docs/voice/SHERPA-NATIVE.md
    :ui:theme            Pixel's 6 art themes (assets/themes/<slug>), TonalSpot M3 schemes, theme picker grid
    :ocr                 git submodule ./ocr (Lens's repo), flavors play|free
    :tesseract4android   ocr/native/tesseract4android, builds the vendored Tesseract4Android tree from source with the NDK

## Toolchain (verified on the box, 2026-11-27)

Gradle 9.9.2 (wrapper) / AGP 9.5.3 (built-in Kotlin) / Kotlin 2.4.21 / JDK 21 (OpenJDK 21.0.13) / NDK r28c 28.2.13676358 /
CMake 3.31.6 / compileSdk 37 (37.2 for our modules; see gradle/libs.versions.toml for why) / targetSdk 36 / minSdk 26.

## Repository layout for publishing

The `ocr` submodule URL is **relative** (`../ocr.git` in `.gitmodules`): the ocr repository must be published **next to**
this repository on the same host and under the same owner (e.g. `https://github.com/<owner>/app` and
`https://github.com/<owner>/ocr`), and keep the name `ocr`. Otherwise `git submodule update --init` fails.
Tesseract4Android is vendored and pruned inside the ocr repo (no nested submodule).

On the box, `../ocr.git` resolves to `/workspace/ebook-app/ocr.git`, which does not exist (the working
clone is `/workspace/ebook-app/ocr`). Do not change `.gitmodules`. In each local clone, set a per-clone
override:

    git config submodule.ocr.url /workspace/ebook-app/ocr

`git submodule sync` overwrites that override from `.gitmodules`; set it again afterwards. See
`CONTRIBUTING.md` and `docs/qa/ci-notes.md`.

## Build

    git submodule update --init
    ./gradlew test                      # every module's JVM unit tests, both flavors (228 tests on 2026-11-27)
    ./gradlew assemblePlayDebug assembleFreeDebug assemblePlayRelease assembleFreeRelease
    ./gradlew checkFreeClasspath        # F-Droid gate on the resolved graph (gms, firebase, mlkit, datatransport, odml, io.legere, *pdfium*)
    scripts/check-free-apk.sh           # same gate on the built free APK (dex classes + native libs)
    scripts/check-16kb.sh               # 16 KB page-size alignment (zip + ELF LOAD segments, 64-bit ABIs)
    scripts/check-dco.sh                # every commit signed off

Dev shortcut: `-Pocr.abis=arm64-v8a` builds Tesseract for one ABI only.
Gradle wrapper: `distributionSha256Sum` is pinned in `gradle/wrapper/gradle-wrapper.properties` (matches
`https://services.gradle.org/distributions/gradle-9.9.2-bin.zip.sha256`, checked 2026-11-27).

Dependency verification: `gradle/verification-metadata.xml` (sha256, 507 components). It covers the debug and release
builds, unit tests, Android lint (`com.android.tools.lint:*`) and androidTest APK assembly (verified by Gauge,
2026-11-27, `docs/qa/ci-notes.md`). Not covered yet: `connectedAndroidTest` on a device and tools not yet added. Regenerate
whenever dependencies change or Robolectric, Roborazzi, Kover, detekt or Macrobenchmark are added:
`./gradlew --write-verification-metadata sha256 test assemblePlayDebug assembleFreeDebug assemblePlayRelease assembleFreeRelease checkFreeClasspath lintPlayRelease lintFreeRelease`.

F-Droid: `dependenciesInfo` is off in `:app` (APK and AAB), so AGP adds no 0x504B4453 dependency-metadata signing block;
CI checks a Gradle-signed free APK with `scripts/check-signing-blocks.py`.

Design decisions: `docs/adr/`.

Read-aloud service / Media3 design (prep): [`docs/read-aloud/DESIGN.md`](docs/read-aloud/DESIGN.md).
