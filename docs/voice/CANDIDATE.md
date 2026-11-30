# Candidate owner voice (run-5090)

The user's cloned Piper/VITS voice is wired in `:tts` as a **candidate** engine
(`OwnerVoiceEngine`, id `owner-voice`, display name "Your voice (candidate)").
This is not a quality-certified release. Formal on-device RTF, a listening
test, and user-recorded references were still outstanding when it was wired.
Do not make quality claims in UI or store copy. `quality_claims` in
`manifest.json` is `false`.

Aaron consented on 2026-11-30 to include this voice in the public Play and
F-Droid apps. See [CONSENT.md](CONSENT.md).

## What ships

| File | Git | Both flavours |
|---|---|---|
| `tts/src/main/assets/voice/candidate/manifest.json` | yes | yes |
| `tokens.txt`, `clusters.json`, `MODEL_CARD.md` | yes | yes |
| `model.ort` (~64 MB, sha256 `5f4a5825…88948`) | **no** | packaged when the sha-pinned fetch (or a local copy) succeeds |
| `tts/src/main/assets/voice/g2p/checkpoint20.npz` | yes (3.3 MB) | yes |
| espeak lexicon under `voice/lexicon/` | yes | yes |

As of 2026-11-30, other apps may use this voice through `ClonedVoiceTtsService`
(`android:enabled="true"` in both flavours). If the voice is turned off or
deleted in Settings, the service reports it as unavailable. This is not a
quality claim.

## How the model reaches each flavour

The same assets are used for `play` and `free`. `model.ort` is not in git
history (the repo does not vendor other 60+ MB models). Both flavours get it
the same way:

1. `VOICE_MODEL=required|none scripts/sync-voice-model.sh` (and
   `VOICE_MODEL=required ./gradlew :tts:syncCandidateVoice`) copies a
   sha256-verified `model.ort` into `tts/src/main/assets/voice/candidate/`.
   `VOICE_MODEL` has no default. The only sources are the pinned URL in
   `scripts/voice-model-pin.env` (`VOICE_MODEL_URL` overrides) or, with
   `GH_TOKEN` / `GITHUB_TOKEN`, the GitHub API. There is no local-path
   fallback.
2. The URL is a GitHub Release asset on tag `voice-run-5090` (see
   [RELEASE-ASSETS.md](RELEASE-ASSETS.md)). As of 2026-11-30 the repository
   is public, so an anonymous fetch of that URL succeeds (64,160,824 B,
   sha256 `5f4a5825…88948`). When `GH_TOKEN` or `GITHUB_TOKEN` is set, the
   script still prefers the GitHub API. CI passes `GITHUB_TOKEN`
   (`contents: read`). The F-Droid buildserver has no token and uses the
   anonymous URL.
3. `VOICE_MODEL=required` fails the build if the model cannot be fetched or
   the sha256 does not match. `VOICE_MODEL=none` does not fetch and fails if
   `model.ort` is already in the tree. CI, release, reproducible, and the
   F-Droid recipe all set `required` (see [FDROID_RECIPE.md](../FDROID_RECIPE.md)).
   After the fetch (or the decision not to fetch),
   `scripts/check-voice-model-in-apk.py` checks the tree and each APK against
   the declared mode: `required` means the pinned `model.ort` is present,
   `none` means it is absent.
4. CI (`ci.yml`, `release.yml`, `reproducible.yml`) and the F-Droid `prebuild:`
   step run the same script. It is not hooked to Gradle `preBuild`, so local
   unit tests do not need the file or a network fetch.
5. When the file is present, AGP packages it in both flavours' APKs
   (`androidResources.noCompress` includes `ort` and `npz`).

Pinned URL:

`https://github.com/aaronaba1221/ebook-app/releases/download/voice-run-5090/model.ort`

The ebook-app and ocr repositories, and this release asset, are public as of
2026-11-30, 3:33 PM America/New_York.

## Runtime config

- Frontend: lexicon + g2p_en OOV, phoneme codepoints, PUA clusters U+E000..U+E004
- `length_scale` 1.08 (pacing knob; 8/32 eval lines were over 220 WPM at 1.0)
- `noise_scale` 0.5, `noise_w` 0.333, 22,050 Hz
- Base checkpoint: `en_US-hifi_tts_92-medium` (not lessac)
- Settings > Read aloud can turn the bundled voice off or delete the on-device copy
