# voice/lexicon assets (placeholder)

`lexicon.txt` and `manifest.json` are **not committed** yet: the generated file is 6.9 MB (1.3 MB gzip), which is not small, and
CONTRIBUTING rule 4 asks for no prebuilt binaries in the repository (F-Droid builds from source). Jojo decides: commit the text file,
or regenerate it in a Gradle prebuild step with `voice/tools/` (needs Python and `piper-tts==1.8.0`).

Generate and install (details and expected sha256 in `voice/tools/README.md`):

    voice/tools/fetch_inputs.sh && python voice/tools/build_lexicon_bundle.py
    cp voice/build/out/bundle/lexicon.txt voice/build/out/bundle/manifest.json tts/src/main/assets/voice/lexicon/

Rules (enforced by `scripts/check-voice-licences.py`): only `lexicon.txt`, `manifest.json`, `lexicon.LICENSE` and this README may
be in this directory; `lexicon.LICENSE` must ship next to the lexicon in every APK; no espeak-ng runtime or `espeak-ng-data`
anywhere. Licence and provenance: `lexicon.LICENSE`.
