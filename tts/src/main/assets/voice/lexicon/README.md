# voice/lexicon assets

`lexicon.txt` (6,941,476 bytes, 178,281 words) is committed as a **prebuilt data asset** together with its generator in
`voice/tools/` (decision by Jojo, 2026-11-27: a Gradle prebuild step would pull Python and piper-tts into every build,
including F-Droid's). The generator, pinned inputs and the regenerate command are the Corresponding Source.

Expected sha256 of `lexicon.txt` (CI: `sha256sum -c voice/tools/output.sha256` from the repo root; `scripts/check-voice-licences.py --tree .` also checks it against the manifest):

    ea67e4c1945957d962849f8d7802dfe5adbebefc898b3c2baf48f9066f9d3d59

Regenerate and verify (details in `voice/tools/README.md`):

    voice/tools/fetch_inputs.sh && python voice/tools/build_lexicon_bundle.py
    sha256sum voice/build/out/bundle/lexicon.txt   # must match the value above

Rules (enforced by `scripts/check-voice-licences.py`): only `lexicon.txt`, `manifest.json`, `lexicon.LICENSE` and this README may
be in this directory; `lexicon.LICENSE` must ship next to the lexicon in every APK; no espeak-ng runtime or `espeak-ng-data`
anywhere. Licence and provenance: `lexicon.LICENSE`.
