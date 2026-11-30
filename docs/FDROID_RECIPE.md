# F-Droid recipe notes (free flavour; not submitted)

This is the comment companion for the free-flavour metadata recipe
(`app.ebook.reader.fdroid`). fdroiddata CI runs `fdroid rewritemeta -l`,
which fails the check when the YAML is not in canonical form.
`rewritemeta` strips comments and reorders fields (for example `timeout`
and `ndk`, `scanignore` before `scandelete`, and a single `build:` /
`postbuild:` command as a scalar). Keep the recipe itself canonical, and
keep the rationale here.

The recipe is a dry-run sketch and has not been submitted. It builds the
`free` flavour only. Native sources and the sha-pinned candidate voice
(`model.ort`) are fetched in `prebuild` so `scan_source` sees them and
so the later network-less `build` does not need to download anything.

As of 2026-11-30, 3:33 PM America/New_York, `aaronaba1221/ebook-app` and
`aaronaba1221/ocr` are public, and the `voice-run-5090` `model.ort`
release asset is anonymously downloadable. The recipe therefore sets
`VOICE_MODEL=required` in both prebuild and postbuild so the cloned
voice ships in the F-Droid (free) APK.

Build behaviour must stay as follows. Do not split the chained
`prebuild`, flip `VOICE_MODEL` back to `none`, drop the msys DLL `rm`,
weaken the `postbuild` required-mode gate, trim `scandelete`, or turn
off `UNSHARE_NET=1` without an explicit decision.

## prebuild

fdroidserver joins `prebuild` entries with `"; "` into one shell running
in `app/`, so a second `cd ..` would leave the checkout and break later
commands (`sync-voice-model.sh` not found; the msys `rm` a silent
no-op). The native-source fetch, voice sync, and msys cleanup therefore
stay one chained entry after `sdkmanager 'cmake;3.31.6'`:

```
cd .. && ANDROID_SDK=$$SDK$$ third_party/sherpa-android-build/build.sh --fetch-only \
  && VOICE_MODEL=required scripts/sync-voice-model.sh \
  && rm -f third_party/sherpa-android-build/src/onnxruntime-1.28.0/cmake/external/git.Win32.2.41.03.patch/msys-2.0.dll \
          third_party/sherpa-android-build/src/onnxruntime-1.28.0/cmake/external/git.Win32.2.41.03.patch/msys-gcc_s-1.dll
```

`VOICE_MODEL=required` fetches `model.ort` from the pinned public URL in
`scripts/voice-model-pin.env` and verifies sha256
`5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948`
(64,160,824 bytes). The fetch has to happen here, before the
network-less `build`. The script uses the anonymous release URL when no
GitHub token is set; F-Droid's buildserver has no `GH_TOKEN`. See
[voice/CANDIDATE.md](voice/CANDIDATE.md) and
[voice/RELEASE-ASSETS.md](voice/RELEASE-ASSETS.md).

Licence and provenance for the weights are in
`tts/src/main/assets/voice/candidate/MODEL_CARD.md` (shipped in the APK)
and [voice/CONSENT.md](voice/CONSENT.md): a fine-tune of the Piper
`en_US-hifi_tts_92-medium` base, whose Hi-Fi TTS training data is
CC BY 4.0, plus the enrolling user's own recordings, with consent to
distribute the candidate in the public Play and F-Droid apps.

The msys DLLs under the ORT git-for-Windows patch are only scanner
warnings, so `scandelete` would leave them; they are not compile inputs.
The `rm -f` in the same chained `prebuild` removes them after the fetch.

## build

```
cd .. && ANDROID_SDK=$$SDK$$ JOBS=2 UNSHARE_NET=1 scripts/ci-build-sherpa-native.sh
```

`UNSHARE_NET=1` is fail-closed: the native compile must run in a
network-less namespace. See [qa/ci-notes.md](qa/ci-notes.md). All
downloads (sherpa/ORT sources and `model.ort`) must already have
finished in `prebuild`.

## postbuild

```
VOICE_MODEL=required python3 ../scripts/check-voice-model-in-apk.py --tree \
  ../tts/src/main/assets/voice/candidate \
  build/outputs/apk/free/release/app-free-release-unsigned.apk
```

This is the required-mode gate: the candidate `model.ort` must be
present in the tree and in the unsigned free APK, with the pinned
sha256. Keep it in lock-step with the `VOICE_MODEL=required` prebuild.

## scandelete and scanignore

`scandelete` covers unused example, test, and binding trees and ORT
prebuilts. The scanner deletes flagged files under these paths; they
are not inputs to the Android compile.

Do not `scandelete` hash-pinned source archives — that would remove the
build inputs. websocketpp's Mach-O `test/http/{a,test,perf}.out` live
only inside the pinned zip (`scanignore`); stripping them would break
the sha256 pin.

`scanignore` is the distfiles and mirror trees plus those pinned
archives (asio, eigen, hclust-cpp, json, kaldi-*, kaldifst, kissfft,
openfst, simple-sentencepiece, utf8proc, websocketpp). `model.ort` is
not on that list: fdroidserver 2.4.6's `scan_source` only treats
extension-less files and `.bin`/`.out`/`.exe` (plus `.so`, `.jar`,
`.apk`, archives, and similar) as binaries, so a non-executable `.ort`
asset is not a scanner hit.

## Other fields

- `License: GPL-3.0-or-later`, `gradle: [free]`, `submodules: true`,
  `ndk: 28.2.13676358` (r28c), `timeout: 14400`.
- `submodules: true` means fdroidserver clones `ocr` via `../ocr.git`
  itself; it has no access to `OCR_READ_TOKEN`. `aaronaba1221/ocr` is
  public as of 2026-11-30, so that anonymous submodule clone works.
  Tesseract4Android is vendored inside the `ocr` tree (not a nested
  git submodule).
- After a recipe edit, `fdroid lint` and `fdroid rewritemeta -l` must
  both pass (`rewritemeta -l` should list no files).
