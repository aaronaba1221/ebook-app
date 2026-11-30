# Model card: owner voice (candidate, run-5090)

* Language: en_US (English, United States)
* Speakers: 1 (the enrolling user)
* Quality: medium architecture (Piper 1.5 VITS); **status: candidate**
* Sample rate: 22,050 Hz
* Export: `model.ort` for the app's from-source minimal ONNX Runtime 1.28.0
* Frontend: espeak-generated lexicon + g2p_en OOV (phoneme codepoints, PUA clusters)

This card is provenance and attribution only. It is not a quality certification.

## Dataset (fine-tune)

Recordings of the user's own voice. Aaron Armstrong consented on 2026-11-30
to distribute this candidate voice in the public Play and F-Droid apps
(see `docs/voice/CONSENT.md`). The model is bound to the enrolling user and
may be used by other apps as a system TextToSpeech engine
(`ClonedVoiceTtsService` is `android:enabled="true"` as of 2026-11-30).
If the voice is turned off or deleted in Settings, that engine reports
the voice as unavailable. This is not a quality certification.

## Training

Fine-tuned from the Piper `en_US-hifi_tts_92-medium` base checkpoint
(https://huggingface.co/datasets/rhasspy/piper-checkpoints,
`epoch=3642-val_mel=0.3319.ckpt`, sha256
`1cf854279c5cd05edab8f749e9f17247adab05c73348edd74f75ab85f2b72c28`).
That base was trained from scratch on reader 92 (Cori Samuel) of the
Hi-Fi Multi-Speaker English TTS Dataset, NVIDIA Corporation (Bakhturina,
Lavrukhin, Ginsburg & Zhang, Interspeech 2021, https://arxiv.org/abs/2104.01497;
https://www.openslr.org/109/), licensed under CC BY 4.0
(https://creativecommons.org/licenses/by/4.0/). The dataset is built from
LibriVox public-domain audiobooks and Project Gutenberg texts.

The Piper project makes no licence grant of its own over voice models
(https://github.com/OHF-Voice/piper1-gpl/blob/main/docs/LICENSING.md, read
2026-11-29). The base MODEL_CARD License line names the Hi-Fi TTS dataset
licence (CC BY 4.0). Fine-tunes of this base carry that attribution
requirement.

Training code (not shipped in the APK): OHF-Voice/piper1-gpl
(https://github.com/OHF-Voice/piper1-gpl), commit
`6aacdbc98eda4b1cb81d960bef7c7fae710b13fd`, GPL-3.0-or-later. The project
licence covers the engine and repository code, not the voice weights.

English diphthongs are merged into single ids (aɪ aʊ eɪ oʊ ɔɪ → U+E000..U+E004).

Default inference in this app: `length_scale` 1.08 (pacing knob; the raw export
used 1.0), `noise_scale` 0.5, `noise_w` 0.333. No quality claims are made here.
