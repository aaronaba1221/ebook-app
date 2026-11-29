// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech

/**
 * Until the user decides open question 1 (expose the cloned voice as a system TTS engine),
 * every language query is not-supported and every synthesis request is rejected with no audio.
 *
 * [TextToSpeechService] / [SynthesisCallback] contract (official docs, checked 2026-11-29):
 * https://developer.android.com/reference/android/speech/tts/TextToSpeechService
 * https://developer.android.com/reference/android/speech/tts/SynthesisCallback
 * [onSynthesizeText][android.speech.tts.TextToSpeechService.onSynthesizeText] must call
 * [SynthesisCallback.done] even after [SynthesisCallback.error], must not retain the callback,
 * and must not stream PCM after an error. This helper never calls [SynthesisCallback.start]
 * or [SynthesisCallback.audioAvailable].
 */
object ClonedVoiceTtsRejection {

    /** [TextToSpeech.LANG_NOT_SUPPORTED] for [android.speech.tts.TextToSpeechService.onIsLanguageAvailable] and onLoadLanguage. */
    @JvmField
    val languageResult: Int = TextToSpeech.LANG_NOT_SUPPORTED

    /** [TextToSpeech.ERROR_NOT_INSTALLED_YET] until a trained voice exists and the user opts in. */
    @JvmField
    val synthesisErrorCode: Int = TextToSpeech.ERROR_NOT_INSTALLED_YET

    /**
     * Reject [callback] with [synthesisErrorCode] and then [SynthesisCallback.done].
     * Never produces audio. Does not retain [callback].
     */
    fun reject(callback: SynthesisCallback) {
        callback.error(synthesisErrorCode)
        callback.done()
    }
}
