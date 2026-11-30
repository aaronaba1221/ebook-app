# GitHub Release for `model.ort` (published)

The `voice-run-5090` GitHub Release already exists on
`aaronaba1221/ebook-app`. As of 2026-11-30, 3:33 PM America/New_York the
repository is public, and an anonymous download of `model.ort` returns
HTTP 200, 64,160,824 bytes, sha256
`5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948`.
Do **not** create another release unless Aaron asks. The staging and
`gh release create` commands below are the historical record of how this
asset was published.

- Tag: `voice-run-5090` (not a `v*.*.*` app tag, so it will not start
  `.github/workflows/release.yml`)
- Asset URL used by `scripts/voice-model-pin.env`, CI, the release
  workflow, and the F-Droid prebuild:
  `https://github.com/aaronaba1221/ebook-app/releases/download/voice-run-5090/model.ort`
- sha256 of `model.ort`:
  `5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948`
  (64,160,824 bytes)

## Staging

```bash
STAGE=/tmp/voice-run-5090-release
mkdir -p "$STAGE"
cp /workspace/voice-training/echo/piper-finetune/run-5090/release/sherpa/model.ort \
  "$STAGE/model.ort"
cp /workspace/voice-training/echo/piper-finetune/run-5090/release/en_US-myvoice-medium.onnx.json \
  "$STAGE/en_US-myvoice-medium.onnx.json"
cp /workspace/ebook-app/app/tts/src/main/assets/voice/candidate/MODEL_CARD.md \
  "$STAGE/MODEL_CARD.md"
(cd "$STAGE" && sha256sum model.ort en_US-myvoice-medium.onnx.json MODEL_CARD.md > SHA256SUMS)
sha256sum -c "$STAGE/SHA256SUMS"
# model.ort must print:
# 5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948
```

`en_US-myvoice-medium.onnx.json` is the Piper export config (sample rate and
the raw training `length_scale`; the app uses 1.08 from `manifest.json`).
`MODEL_CARD.md` is the attribution / licence notice for the fine-tune and
the CC BY 4.0 Hi-Fi TTS base (reader 92).

## Upload command (do not run until Aaron says yes)

```bash
gh release create voice-run-5090 \
  --repo aaronaba1221/ebook-app \
  --title "Candidate owner voice (run-5090)" \
  --notes "Sha256-pinned candidate owner-voice assets for Play and F-Droid builds. model.ort (sha256 5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948) is fetched by scripts/sync-voice-model.sh. This is not a quality-certified voice. See docs/voice/CANDIDATE.md and docs/voice/CONSENT.md." \
  "$STAGE/model.ort" \
  "$STAGE/en_US-myvoice-medium.onnx.json" \
  "$STAGE/MODEL_CARD.md" \
  "$STAGE/SHA256SUMS"
```

After it is published, confirm:

```bash
curl -fsSL -o /tmp/model.ort \
  https://github.com/aaronaba1221/ebook-app/releases/download/voice-run-5090/model.ort
echo "5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948  /tmp/model.ort" | sha256sum -c
```

The F-Droid recipe now sets `VOICE_MODEL=required` in prebuild and
postbuild so a missing or mismatched model fails the build. There is no
default; the recipe must set `required` or `none`. See
[FDROID_RECIPE.md](../FDROID_RECIPE.md).
