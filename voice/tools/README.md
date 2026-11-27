# voice/tools: build-time lexicon generator

Generates the English pronunciation lexicon (`lexicon.txt` + `manifest.json`) that the app's text frontend reads from
`tts/src/main/assets/voice/lexicon/`. **Build-time only, never shipped in the APK.** It runs `piper-tts` (GPL-3.0, bundles
espeak-ng) to phonemize words exactly as the Piper voice's training frontend did, so the generated data is treated as
GPL-3.0-or-later (decision 2026-11-27: `../LICENSE_AUDIT.md` section D; `tts/src/main/assets/voice/lexicon/lexicon.LICENSE`).
The code here is our own GPL-3.0-or-later code (plain header, no ML Kit permission, because it drives GPL tools). **espeak-ng
itself is not vendored**; it arrives only inside the pinned `piper-tts` wheel.

## Pinned inputs

| What | Pin | sha256 (see `inputs.sha256`) |
|---|---|---|
| Tool | `piper-tts==1.8.0` (`requirements.txt`; bundles espeak-ng 1.52.0.1, exact upstream commit UNVERIFIED) | n/a |
| Python | 3.9+ (generated with 3.13 on 2026-11-27) | n/a |
| CMUdict (words only) | cmusphinx/cmudict commit `74790861f652b15e4ac49015a90074ad62a27690` | `81917843…1c3d22` |
| 7 Gutenberg texts (US public domain, GITenberg mirror) | ids 11, 36, 120, 1260, 1342, 1661, 2701 at the commits listed in `fetch_inputs.sh` | in `inputs.sha256` |
| sherpa-onnx `lexicon-en-us.txt` (keys only) | release asset `tts-models` (mutable; verified by sha) | `8b67ae54…ef73a` |
| Base voice config | rhasspy/piper-voices commit `5ec43b186ef915a195d3ddbcfd9916e76c503c3f`, `en_US-hifi_tts_92-medium.onnx.json` | `e593b75c…e288b` |
| Settings | `TOPN=3000` overlay words (env `TOPN`), voice `en-us`, Piper vowel clusters from the config | n/a |

## Regenerate

    cd voice/tools
    python3 -m venv /tmp/voice-venv && /tmp/voice-venv/bin/pip install -r requirements.txt
    ./fetch_inputs.sh                                  # downloads into voice/build/inputs (git-ignored) and checks sha256
    /tmp/voice-venv/bin/python build_lexicon_bundle.py # writes voice/build/out/bundle/{lexicon.txt,manifest.json}
    cp ../build/out/bundle/lexicon.txt ../build/out/bundle/manifest.json ../../tts/src/main/assets/voice/lexicon/
    ../../scripts/check-voice-licences.py --tree ../..

`VOICE_BUILD_DIR` moves the build directory. Takes about 2 minutes on a laptop CPU (not timed precisely).

## Expected output

* `lexicon.txt`: **6,941,476 bytes (1.30 MB gzip), 178,281 words, sha256
  `ea67e4c1945957d962849f8d7802dfe5adbebefc898b3c2baf48f9066f9d3d59`**. Reproduced byte-for-byte on 2026-11-27 from a clean
  venv, the pinned inputs and this directory's code (identical to the original prototype build).
* `manifest.json` carries the same `lexicon_sha256` plus `espeak_via: "piper-tts 1.8.0"`, `words`, `overlay_words` (3000), `books`
  and `context_sentences_used` (12345); only its `created` timestamp differs between runs.

If the sha256 differs, something in the pinned inputs or the tool moved: do not ship it until `manifest.json`,
`../LICENSE_AUDIT.md` and `lexicon.LICENSE` are updated.

## Files

`build_lexicon_bundle.py` (generator), `common.py`, `lexicons.py`, `ref_phonemize.py` (the piper-tts/espeak call),
`sherpa_emu.py` (key normalisation and lexicon parsing), `fetch_inputs.sh`, `inputs.sha256`, `requirements.txt`.
The evaluation scripts of the prototype (PER measurements) are not copied; they stay in the voice workspace.
