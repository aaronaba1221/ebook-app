# Licence ledger (app repository)

> Started 2026-11-27 for the voice stack, because CONTRIBUTING.md rules 1 and 2 ask for an app ledger "once it exists".
> The OCR/PDF/Tesseract rows live in `ocr/LICENSES.md` (owned by Lens, a submodule); this file does not repeat them.
> Machine-checked policy: `scripts/licence-policy.json` (Maven licences via `scripts/licence-report.py`; voice assets and
> forbidden espeak-ng material via `scripts/check-voice-licences.py`). The GPLv3 section 7 ML Kit permission in `LICENSE`
> (copied from `ocr/docs/GPL_EXCEPTION.md`) was finalized as is by the copyright holder on 2026-11-29, with the risk
> accepted without counsel review. Attribution review remains open. Not legal advice.

## D. Voice and read-aloud components (voice/LICENSE_AUDIT.md has the primary-source citations)

| Component | Licence | Flavours | What ships | Status |
|---|---|---|---|---|
| Piper base voice `en_US-hifi_tts_92-medium` | CC BY 4.0 (dataset: Hi-Fi TTS, NVIDIA Corporation; MODEL_CARD and OpenSLR 109, re-checked 2026-11-29) | play, free | attribution only (the shipped weights are the fine-tune below) | OK with credit (NOTICE, in-app, MODEL_CARD.md) |
| Candidate cloned voice `run-5090` (fine-tune of the base) | User's recordings + CC BY 4.0 attribution for the base. Piper grants no licence over weights (`docs/LICENSING.md`). Labelled **candidate**; no quality claims. | play, free | `model.ort` (sha256-pinned, not in git) + `tokens.txt` + `clusters.json` | OK with credit; fetch via `scripts/sync-voice-model.sh` |
| Piper training code (OHF-Voice/piper1-gpl @ 6aacdbc, used for run-5090) | GPL-3.0-or-later | none | nothing (trainer only, not in the APK) | Documented in NOTICE; gate still forbids piper1-gpl in an APK |
| sherpa-onnx 2.0.3 | Apache-2.0 | play, free | `.so` (arm64-v8a, x86_64), built from source | OK; no NOTICE file upstream; LICENSE.sherpa-onnx packaged |
| AndroidX Media3 1.11.1 (`media3-exoplayer`, `media3-session`, `media3-common`) | Apache-2.0 | play, free | AAR (no native in these artifacts) | Wired as a `:feature:player` dependency (2026-11-29). Official androidx/media tag 1.11.1 and the 1.11.1 Google Maven AARs have **no NOTICE file** to excerpt (checked 2026-11-29; see NOTICE). Official notes: https://developer.android.com/jetpack/androidx/releases/media3 |
| AndroidX DataStore Preferences 1.3.0 (`datastore-preferences`) | Apache-2.0 | play, free | AAR | Wired as a `:feature:player` dependency (2026-11-29) for the cloned-voice explainer DataStore flag. Checked against https://developer.android.com/jetpack/androidx/releases/datastore (Version 1.3.0, 21 Oct 2026) and Google Maven metadata (`<release>1.3.0</release>`, lastUpdated 20261021170535). |
| ONNX Runtime 1.28.0 (from-source minimal) | MIT | play, free | `libonnxruntime.so` (arm64-v8a, x86_64) | OK; LICENSE.onnxruntime and ThirdPartyNotices.onnxruntime.txt packaged from the ORT 1.28.0 source tree |
| g2p_en (OOV model, Kotlin port in `:tts`) | Apache-2.0 (repo / PyPI 2.1.0); trained on CMUdict | play, free | `tts/src/main/assets/voice/g2p/checkpoint20.npz` (3,342,298 B, sha256 `b8af35e4…d8c6`) | OK with notice |
| CMUdict | BSD-2-style (CMU notice) | play, free | word list only (build input); fallback pack | OK; notice in NOTICE |
| **espeak-ng-generated lexicon (data)** | **GPL-3.0-or-later (conservative treatment)** | **play, free** | `tts/src/main/assets/voice/lexicon/` | **Recorded exception, see E** |
| espeak-ng runtime, `espeak-ng-data`, piper-phonemize, piper1-gpl | GPL-3.0-or-later | none | nothing | **Forbidden in the APK** (gate: `check-voice-licences.py`) |
| OpenPhonemizer, MFA aligner models, Kokoro/misaki | BSD-3-Clause-Clear (BY-SA-trained) / CC BY with non-commercial corpora / Apache-2.0 | none | nothing | Not shipped (audit sections 2.5-2.7) |

## E. Recorded exceptions to CONTRIBUTING.md rule 1 (third-party GPL material)

### E1. espeak-ng-generated pronunciation lexicon (data only)

* **Licence:** GPL-3.0-or-later (conservative treatment; arguably data derived from espeak-ng).
* **Flavours:** `play` and `free`.
* **Asset path:** `tts/src/main/assets/voice/lexicon/` (`lexicon.txt`, `manifest.json`, `lexicon.LICENSE`, `README.md`).
  `lexicon.txt` is committed (6,941,476 bytes, sha256 `ea67e4c1945957d962849f8d7802dfe5adbebefc898b3c2baf48f9066f9d3d59`; e37c74c).
* **Generator source:** `voice/tools/build_lexicon_bundle.py` and its helpers (our own GPL-3.0-or-later code).
* **Pinned input:** espeak-ng 1.52.0.1 as bundled in `piper-tts==1.8.0` (`voice/tools/requirements.txt`); the other pinned inputs are
  in `voice/tools/fetch_inputs.sh` and `inputs.sha256`. Expected `lexicon.txt` sha256
  `ea67e4c1945957d962849f8d7802dfe5adbebefc898b3c2baf48f9066f9d3d59`.
* **Decision:** the user, relayed by Jojo, 2026-11-27 (America/New_York): "I recommend using espeak if it is the preferred
  pronunciation dictionary for both android and f Droid." Reference: `voice/LICENSE_AUDIT.md` section D; CONTRIBUTING.md rule 1.
* **Risk note:** not covered by the GPLv3 section 7 ML Kit permission (`LICENSE`), because that permission cannot release
  espeak-ng's authors' terms. In `play`, where the app also contains proprietary ML Kit, the lexicon may be a GPL-covered input to a
  combined work that the permission does not reach. **Risk accepted by the user, no counsel review requested** (2026-11-27, relayed
  by Jojo: "I accept the risk, no lawyer review needed."). Mitigation: the lexicon is a swappable data asset with a CMUdict +
  g2p_en fallback (PER 5.76 % vs 2.20 %), so the choice can be reversed without re-fine-tuning the voice.
* **Out-of-vocabulary words:** g2p_en (Apache-2.0) in both flavours (user, 2026-11-27, relayed by Jojo: "Yes, use g2p_en for unknown
  words in both versions."). Not OpenPhonemizer (BY-SA-trained weights), not the espeak-ng runtime (GPL code).
* **Does not allow:** the espeak-ng runtime or code (`libespeak-ng`, `espeakbridge`, piper-phonemize), `espeak-ng-data/`, or any
  other espeak-ng material in an APK. `scripts/check-voice-licences.py` fails on all of those.

## F. Import formats

Aaron, in his own words at 12:31 PM ET on 2026-12-01: make any necessary changes so the next APK opens all conceivable DRM-free ebook file types, and he accepts the licensure risk. That acceptance covers the three libraries below. It does not cover decrypting Adobe ADEPT, Readium LCP, or Kindle DRM, and it does not cover trying archive or PDF passwords. Those files are still detected and refused.

| Component | Licence | Flavours | What ships | Status |
|---|---|---|---|---|
| junrar 8.1.2 (`com.github.junrar:junrar`) | UnRAR license | play, free | Maven jar. Extracts clear CBR/RAR only. `Junrar.extract(file, dest)` is called with no password. | **Owner-accepted risk.** The global UnRAR deny in `scripts/licence-policy.json` still applies to every other module. `owner_accepted_modules` names only `com.github.junrar:junrar`. |
| SLF4J 2.0.17 (`org.slf4j:slf4j-api`) | MIT | play, free | Maven jar, the logging API junrar pulls in. | Allowed. |
| libmobi 0.12 (commit `85dcfe803fc2a21020ddcf15c3eb66b93d388add`) | LGPL-3.0-or-later | play, free | `libebookcodecs.so`, built from `native/libmobi` with `USE_ENCRYPTION` off. `encryption.c` is not compiled. | **Owner-accepted risk.** Encrypted MOBI/AZW is refused. |
| DjVuLibre 3.5.27.1 (commit `4e04145b823ed77a5435fa3dd25e44165a1c7a3c`) | GPL-2.0-or-later | play, free | Same `libebookcodecs.so`, from `native/djvulibre`. JPEG and iconv are compiled out (Bionic iconv needs API 28). `pthread_cancel` is a no-op because Bionic does not provide it. | **Owner-accepted risk.** Ships in Play as well as F-Droid. |

PalmDOC (compression 1 and 2), FB2, FB2.ZIP, DOCX, RTF, TXT, HTML, Markdown, XPS, CBZ, and clear PDF stay project code. PDF text-layer decisions still go through the existing `:ocr` probe. Scanned pages use the existing `OcrPageRouter`.

Still refused, with no decryption and no password attempt: Adobe ADEPT, Readium LCP, other EPUB encryption that is not font-only obfuscation, Kindle encryption types, password-protected RAR, encrypted PDF, encrypted DOCX, Topaz (`TPZ0`), and KFX/AZW8. Font-only obfuscation, including IDPF embedding and Adobe `pdf/enc#RC` on font files only, opens.

Considered and not added: libarchive, Readium LCP, readium-adapter-pdfium, readium-adapter-pspdfkit. No JitPack repository.

## G. Original art

| Component | Licence | Flavours | What ships | Status |
|---|---|---|---|---|
| Art themes (Midnight Stacks, Mossy Hollow, Ice Crypt, Rose Window Chapel, Bog Witch Cottage, Alchemist's Lab) | GPL-3.0-or-later | play, free | Bundled stills and 48-frame loops in `:ui:theme` assets (`themes/<slug>/`, Pixel v4 packs). Original painterly-splat dioramas; see `ui/LICENSES.md`. |
| Launcher icon ("Read by Firelight", Midnight Stacks) | GPL-3.0-or-later | play, free | Adaptive icon in `app/src/main/res/` (`mipmap/`, `drawable/`). The Play store 512 px asset lives in `design/launcher-icon/play_store_512.png` and is not packaged in the APK. Original art by the project. |
