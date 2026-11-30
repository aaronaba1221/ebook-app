# Candidate owner voice (run-5090)

The user's cloned Piper/VITS voice is wired in `:tts` as a **candidate** engine
(`OwnerVoiceEngine`, id `owner-voice`, display name "Your voice (candidate)").
This is not a quality-certified release. Formal on-device RTF, a listening
test, and user-recorded references were still outstanding when it was wired.

## What ships

| File | Git | Both flavours |
|---|---|---|
| `tts/src/main/assets/voice/candidate/manifest.json` | yes | yes |
| `tokens.txt`, `clusters.json`, `MODEL_CARD.md` | yes | yes |
| `model.ort` (~64 MB, sha256 `5f4a5825…88948`) | **no** | packaged when present |
| `tts/src/main/assets/voice/g2p/checkpoint20.npz` | yes (3.3 MB) | yes |
| espeak lexicon under `voice/lexicon/` | yes | yes |

`ClonedVoiceTtsService` stays `android:enabled="false"` until the user answers
whether other apps may use the voice.

## How the model reaches each flavour

The same assets are used for `play` and `free`. `model.ort` is not in git
history (the repo does not vendor other 60+ MB models). Both flavours get it
the same way:

1. `scripts/sync-voice-model.sh` copies a sha256-verified `model.ort` into
   `tts/src/main/assets/voice/candidate/`. Source is `$1`, `$VOICE_MODEL_DIR`,
   `$VOICE_MODEL_URL`, or a well-known local path.
2. `./gradlew :tts:syncCandidateVoice` is the same hook (optional; not part of
   `preBuild`, so CI and unit tests do not need the 64 MB file). If the file
   is absent, `OwnerVoiceEngine` reports unavailable.
3. When the file is present, AGP packages it in both flavours' APKs
   (`androidResources.noCompress` includes `ort` and `npz`).

### F-Droid (free)

`prebuild:` should fetch the sha256-pinned `model.ort` the same way it already
fetches ORT and sherpa sources (`scripts/sync-voice-model.sh` with
`VOICE_MODEL_URL`). There is **no public URL yet**: the GitHub repos are
private, and creating a GitHub Release needs the user's yes (same rule as the
proposed ORT tarball mirror). Until that URL exists, a complete F-Droid APK
needs the file supplied on the build machine. See
`third_party/sherpa-android-build/docs/FDROID_RECIPE.md`.

### Play

Same packaging. The Play APK also contains this candidate voice; store listing
copy must not make quality claims until the S22 bench and a listening pass
are done.

## Runtime config

- Frontend: lexicon + g2p_en OOV, phoneme codepoints, PUA clusters U+E000..U+E004
- `length_scale` 1.08 (pacing knob; 8/32 eval lines were over 220 WPM at 1.0)
- `noise_scale` 0.5, `noise_w` 0.333, 22,050 Hz
- Base checkpoint: `en_US-hifi_tts_92-medium` (not lessac)
