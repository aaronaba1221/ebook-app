# Readium navigator spike

Phase 1 of the reader rebuild, measured on 2026-12-03 against Readium Kotlin Toolkit **3.4.0** from Maven Central. The navigator is off unless Settings → Read aloud → “Readium navigator for EPUB (experimental)” is on. The WebView reader remains the default.

## What was wired

| Module | Role |
| --- | --- |
| `org.readium.kotlin-toolkit:readium-shared:3.4.0` | Locator, publication, content iterator |
| `org.readium.kotlin-toolkit:readium-streamer:3.4.0` | Opens an EPUB (`AssetRetriever` + `PublicationOpener`) |
| `org.readium.kotlin-toolkit:readium-navigator:3.4.0` | `EpubNavigatorFragment` hosted in Compose |

Not added, and not pulled in transitively: `readium-lcp`, `readium-adapter-pdfium`, `readium-adapter-pspdfkit`. `settings.gradle.kts` still has only Google and Maven Central. No JitPack repository.

`DefaultPublicationParser` is constructed with `pdfFactory = null`. `PublicationOpener` is given no content-protection list, so the toolkit’s fallback marks Readium LCP and Adobe ADEPT as restricted and does not decrypt them. `allowUserInteraction` is false and no passphrase is passed. A restricted publication is closed and the reader shows “This app does not remove DRM.”

## F-Droid / licence

`scripts/licence-report.py` on both `playReleaseRuntimeClasspath` and `freeReleaseRuntimeClasspath` (214 and 190 modules) reports every new module `ok`:

| Module | SPDX |
| --- | --- |
| readium-shared, readium-streamer, readium-navigator 3.4.0 | BSD-3-Clause |
| org.jsoup:jsoup 1.23.2 | MIT |
| com.jakewharton.timber:timber 5.0.1 | Apache-2.0 |
| com.mcxiaoke.koi:core 0.5.5 | Apache-2.0 |
| kotlinx-datetime 0.8.0 | Apache-2.0 (already covered by the Kotlin notice) |

Koi 0.5.5 declares `com.android.support:support-v4`. The streamer POM excludes it, and this project excludes `com.android.support` again. Neither release classpath contains `com.android.support`, JitPack, `readium-lcp`, or a Readium Pdfium adapter. The free classpath does not contain `io.legere` / pdfium; the Play classpath still has the existing `io.legere:pdfiumandroid:2.0.3` only.

Readium 3.4.0’s AAR metadata requires core library desugaring. `:app` and `:feature:reader` set `isCoreLibraryDesugaringEnabled` and depend on `com.android.tools:desugar_jdk_libs:2.1.5`. Its POM name is “GNU General Public License, version 2, with the Classpath Exception”, which is already on the allow list as `GPL-2.0-with-classpath-exception`. An exact alias was added so the report does not classify that string as `GPL-2.0-only` (the shorter “version 2” alias is a substring of the classpath-exception name). Desugar does not appear on `releaseRuntimeClasspath`; it is a build transform. The notices screen still names it.

The navigator no longer embeds a NanoHTTPD server. `WebViewServer` serves resources through `androidx.webkit.WebViewAssetLoader`.

## Behaviour checked in

- Paginated layout (`scroll = false`, one column, spreads never). The reader’s Scroll switch submits `EpubPreferences(scroll = true)`.
- Page colours come from `ReaderPalettes` (light, sepia, dark), with `publisherStyles = false` so those colours apply.
- Narration text is the publication **content iterator**: each `Content.TextElement` segment is concatenated in order. A segment’s start offset is its index in that string, so a highlight offset is a display offset. JVM test `DisplayAndGestureTest` locks the concatenation.
- The sentence tint and line band now follow the audio playhead (`AudioTrack.getTimestamp` frames, mapped through each sentence's sample range). They are not a wall-clock fraction of the chapter. Word placement inside a sentence is still the character-weighted estimate. `SpokenDisplayMap` sends spoken expansions ("forty-two", "Doctor") back to the displayed token ("42", "Dr."). Pause holds the mark, and every skip or seek is one `SeekTo`.
- `EpubNavigatorFragment` is added with `EpubNavigatorFactory.createFragmentFactory` inside a `FragmentContainerView`. `MainActivity` extends `FragmentActivity` for that host.
- Edge quarters call `goBackward` / `goForward`. The centre toggles chrome. Volume keys are not intercepted (`ReaderGestures.VOLUME_KEYS_TURN_PAGES` is false).

## APK size

Release builds of both flavours succeed with R8 (`minifyPlayReleaseWithR8` / the free equivalent) when the sherpa-onnx `.so` sync is skipped. Those libraries are built from source in CI and are not in this checkout, so the APKs below omit `libsherpa-onnx-jni.so` and `libonnxruntime.so`. The same omission is in the baseline, which is `cursor/play-readiness-b860` at `532ac7c` built with the same Gradle command.

Uncompressed Maven artifacts added by the spike (AAR/JAR bytes in the Gradle cache, before R8):

| Artifact | bytes |
| --- | ---: |
| readium-navigator 3.4.0 | 1,147,626 |
| readium-shared 3.4.0 | 1,554,094 |
| readium-streamer 3.4.0 | 300,234 |
| jsoup 1.23.2 | 537,806 |
| timber 5.0.1 | 32,329 |
| koi 0.5.5 | 95,972 |
| kotlinx-datetime-jvm 0.8.0 | 724,820 |
| androidx.webkit 1.17.0 (new via Readium) | 292,667 |
| viewbinding 9.3.1 | 1,861 |
| **sum** | **4,687,409** |

Release APKs, sherpa natives omitted, `versionCode` forced to 100:

| APK | baseline bytes | this branch bytes | delta |
| --- | ---: | ---: | ---: |
| app-play-release-unsigned.apk | 63,927,698 | 65,171,292 | +1,243,594 (1.19 MiB) |
| app-free-release-unsigned.apk | 44,434,586 | 45,888,786 | +1,454,200 (1.39 MiB) |

CI’s “APK sizes” step is the number that includes the sherpa libraries. The delta above is the Readium cost after R8 on an otherwise identical tree.

## Blockers and limits

- The spike overlay owns taps, so Readium’s own swipe and selection do not receive them. Edges turn pages; the centre toggles chrome.
- Content-iterator sentence boundaries in the spike are a local `.` / `!` / `?` / newline split of the iterator text. The production segmenter is unchanged. Offsets still address the iterator string.
- `desugar_jdk_libs` is required. It is GPL-2.0 with the classpath exception, not Apache-2.0.
- Koi 0.5.5 is an old Apache-2.0 AAR (Kotlin 1.1 era) that the streamer still depends on. It is source-compatible and on Maven Central. Its Support-v4 dependency is excluded.
- Fixed formats stay on the app’s own page viewer. Readium is the default for text formats that have a cached `book.epub`.
- The highlight follows the audio playhead. Fixed pages draw that offset as a sentence tint and a line band.
- DRM is refused. Nothing in this spike decrypts LCP, ADEPT, or any other scheme.

## Decision recorded for positions

`ReadingPositionStore` used to be `chapter scrollY charOffset sentenceIndex zoom` with `scrollY` in pixels. It now stores a Readium-style locator JSON document. A legacy string is still decoded. On open, a stored record wins over `Book.lastLocator`, because the store is what the reader wrote on the last pause; `Book.lastLocator` is used only when the store is empty, and both are rewritten to the same locator. Fixed formats (`PDF`, `DjVu`, `CBZ`, `CBR`, scans) become `page/{index}` plus `inPageOffset`. Reflow formats become `spine/{index}.xhtml` plus `progression` when the chapter’s max scroll is known, and the pixel scroll is kept beside it so the WebView can restore. `locations.position` for a fixed page is one-based (`pageIndex + 1`), matching Readium; `pageIndex` in the extension locations stays zero-based.

## Fixed pages

PDF, DjVu, CBZ, CBR, and scans stay one bitmap at a time. The page width fills the screen; pinch and double-tap use the existing zoom (1 to 4), which is the in-tree stand-in for Telephoto. Neighbour pages are still prefetched, and leaving the page cancels that load. Play speaks the page through the same display-offset map as reflow text. On Play the boxes come from Pdfium character rectangles in the Play build when the page has them, otherwise from `PdfRenderer` text bounds on API 35, otherwise from the OCR words already in the app. DjVu uses its hidden text layer, and OCRs the bitmap when that layer is empty. The line rectangle is the accurate band; word boxes only slice a line when the extractor did not return words. A manual turn still detaches and does not start speech. Play or Back to voice follows again.
