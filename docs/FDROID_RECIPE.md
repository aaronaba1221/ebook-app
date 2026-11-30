# F-Droid recipe notes (free flavour; not submitted)

This is the comment companion for the free-flavour metadata recipe
(`app.ebook.reader.fdroid`). fdroiddata CI runs `fdroid rewritemeta -l`,
which fails the check when the YAML is not in canonical form.
`rewritemeta` strips comments and reorders fields (for example `timeout`
and `ndk`, `scanignore` before `scandelete`, and a single `build:` /
`postbuild:` command as a scalar). Keep the recipe itself canonical, and
keep the rationale here.

The recipe is a dry-run sketch and has not been submitted. It builds the
`free` flavour only. Native sources are fetched in `prebuild` so
`scan_source` sees them.

Build behaviour must stay as follows. Do not split the chained
`prebuild`, flip `VOICE_MODEL`, drop the msys DLL `rm`, weaken the
`postbuild` none-mode gate, trim `scandelete`, or turn off
`UNSHARE_NET=1` without an explicit decision.

## prebuild

fdroidserver joins `prebuild` entries with `"; "` into one shell running
in `app/`, so a second `cd ..` would leave the checkout and break later
commands (`sync-voice-model.sh` not found; the msys `rm` a silent
no-op). The fetch, voice sync, and msys cleanup therefore stay one
chained entry after `sdkmanager 'cmake;3.31.6'`:

```
cd .. && ANDROID_SDK=$$SDK$$ third_party/sherpa-android-build/build.sh --fetch-only \
  && VOICE_MODEL=none scripts/sync-voice-model.sh \
  && rm -f third_party/sherpa-android-build/src/onnxruntime-1.28.0/cmake/external/git.Win32.2.41.03.patch/msys-2.0.dll \
          third_party/sherpa-android-build/src/onnxruntime-1.28.0/cmake/external/git.Win32.2.41.03.patch/msys-gcc_s-1.dll
```

`VOICE_MODEL=none`: the anonymous pin URL 404s while the repo is
private. Flip the prebuild and the postbuild gate to
`VOICE_MODEL=required` once the repo (or the asset) is public. See
[voice/CANDIDATE.md](voice/CANDIDATE.md) and
[voice/RELEASE-ASSETS.md](voice/RELEASE-ASSETS.md).

The msys DLLs under the ORT git-for-Windows patch are only scanner
warnings, so `scandelete` would leave them; they are not compile inputs.
The `rm -f` in the same chained `prebuild` removes them after the fetch.

## build

```
cd .. && ANDROID_SDK=$$SDK$$ JOBS=2 UNSHARE_NET=1 scripts/ci-build-sherpa-native.sh
```

`UNSHARE_NET=1` is fail-closed: the native compile must run in a
network-less namespace. See [qa/ci-notes.md](qa/ci-notes.md).

## postbuild

```
VOICE_MODEL=none python3 ../scripts/check-voice-model-in-apk.py --tree \
  ../tts/src/main/assets/voice/candidate \
  build/outputs/apk/free/release/app-free-release-unsigned.apk
```

This is the none-mode gate: the candidate `model.ort` must be absent
from the tree and the unsigned free APK. Keep it in lock-step with the
`VOICE_MODEL=none` prebuild.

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
openfst, simple-sentencepiece, utf8proc, websocketpp).

## Other fields

- `License: GPL-3.0-or-later`, `gradle: [free]`, `submodules: true`,
  `ndk: 28.2.13676358` (r28c), `timeout: 14400`.
- `submodules: true` means fdroidserver clones `ocr` via `../ocr.git`
  itself; it has no access to `OCR_READ_TOKEN`. The `ocr` repo must be
  public at F-Droid submission time (see [qa/ci-notes.md](qa/ci-notes.md)
  section 3a).
- After a recipe edit, `fdroid lint` and `fdroid rewritemeta -l` must
  both pass (`rewritemeta -l` should list no files).
