# Owner-voice distribution consent record

- **Date:** 2026-11-30, 6:36 AM America/New_York
- **Person:** Aaron Armstrong, the enrolling speaker and app owner
- **Voice:** his own cloned Piper/VITS voice, training run `run-5090`
  (`model.ort` sha256
  `5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948`),
  labelled **candidate** (`quality_claims` is false)
- **Decision:** the cloned voice should be included in the public app
  (Google Play and F-Droid)

This file is the repository record of that decision. It authorizes
distributing this model as part of the Ebook Reader application so the app
can read books aloud in Aaron's voice, inside the app, on both public
flavours.

A second decision on 2026-11-30, 3:27 PM America/New_York, authorizes
exposing this same voice as a system TextToSpeech engine so other apps
on the phone can use it (`ClonedVoiceTtsService` is `android:enabled="true"`
in both flavours). If the voice is turned off or deleted in Settings >
Read aloud, the engine must report the voice as unavailable.

It does **not** authorize:

- quality or resemblance claims in store listing copy or promotional
  material (the voice remains a candidate until the on-device bench and a
  listening pass are done)
- use of the voice for impersonation, phone calls, or any other product

The in-app first-run sheet and the Settings > Read aloud supporting text use
Wren's "AI voice" copy so listeners can tell the speech is AI-generated.
Settings can turn the bundled voice off or delete the on-device copy.
Removing the model from future public builds is a separate distribution
decision.

This record is dated 2026-11-30 and applies to run-5090 as pinned in
`tts/src/main/assets/voice/candidate/manifest.json`.
