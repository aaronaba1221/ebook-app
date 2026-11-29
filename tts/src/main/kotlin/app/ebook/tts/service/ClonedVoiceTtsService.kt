// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService

/**
 * STUB system TTS engine so other apps can, **if the user opts in**, speak with the owner's
 * cloned voice. In-app read-aloud does **not** go through this service; it uses [app.ebook.tts.SpeechEngine]
 * plus the Media3 [app.ebook.feature.player.ReadAloudPlaybackService] path. See
 * `docs/read-aloud/DESIGN.md` § architecture and open question "Expose the cloned voice to other apps?".
 *
 * Required overrides are those listed by
 * [TextToSpeechService](https://developer.android.com/reference/android/speech/tts/TextToSpeechService):
 * [onIsLanguageAvailable], [onLoadLanguage], [onGetLanguage], [onSynthesizeText], [onStop].
 *
 * Contract that the full build must honour (same documentation page, plus
 * [SynthesisCallback](https://developer.android.com/reference/android/speech/tts/SynthesisCallback)):
 * - [onSynthesizeText] runs on a single synthesis thread, not the main thread, and must be
 *   synchronous: do not retain [callback] or call it after this method returns.
 * - Stream PCM with [SynthesisCallback.start], [SynthesisCallback.audioAvailable], then
 *   [SynthesisCallback.done]. Call [SynthesisCallback.done] even after [SynthesisCallback.error].
 * - Call [SynthesisCallback.rangeStart] with phoneme-weighted frame markers so clients receive
 *   [android.speech.tts.UtteranceProgressListener.onRangeStart] (API 26+, our minSdk).
 *
 * Prep behaviour: every language request is "not supported" and synthesis reports
 * [TextToSpeech.ERROR_NOT_INSTALLED_YET] until the trained voice passes the eval gates and the
 * user has opted in. The component is declared in the manifest but this gating keeps the voice
 * off the system engine list until that decision is made.
 */
class ClonedVoiceTtsService : TextToSpeechService() {

    @Volatile private var stopRequested = false

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        // Opt-in + model-ready gate lands in the full build. Until then, stay off the system list.
        return TextToSpeech.LANG_NOT_SUPPORTED
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetLanguage(): Array<String> {
        // ISO-3 language / country. minSdk is 26, so the framework rarely calls this
        // (not required as of API 18); keep a stable en-US triple for the stub.
        return arrayOf("eng", "USA", "")
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (callback == null) return
        stopRequested = false
        // SynthesisCallback.error + done must both be called; done() is required even after error.
        callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET)
        callback.done()
    }

    override fun onStop() {
        stopRequested = true
    }
}
