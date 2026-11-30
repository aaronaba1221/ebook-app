# Candidate owner voice (run-5090)

This directory holds the config and sidecar files for the user's cloned Piper/VITS
voice, labelled **candidate**. It is not a product-quality claim: formal on-device
RTF, a listening test, and user-recorded references were still outstanding when
this was wired.

| File | In git? | Notes |
|---|---|---|
| `manifest.json` | yes | ids, default `length_scale` 1.08, sha256 pins |
| `tokens.txt` | yes | 166 Piper symbols including PUA clusters U+E000..U+E004 |
| `clusters.json` | yes | diphthong → PUA map |
| `model.ort` | **no** (~64 MB) | fetched/copied by `scripts/sync-voice-model.sh` |
| `MODEL_CARD.md` | yes | provenance only |

Both the `play` and `free` flavours package the same files when `model.ort` is
present at build time. If it is absent, the APK still builds and
`OwnerVoiceEngine` reports unavailable.

Do not put quality scores (UTMOS, WER, similarity) in store listings or UI
strings until the S22 bench and a listening pass are done.
