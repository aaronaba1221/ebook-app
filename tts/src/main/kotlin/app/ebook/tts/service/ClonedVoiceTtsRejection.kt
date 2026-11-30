// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech

/**
 * Rejects a [SynthesisCallback] with an error and then [SynthesisCallback.done],
 * producing no audio.
 *
 * [TextToSpeechService] / [SynthesisCallback] contract (official docs, checked 2026-11-29):
 * https://developer.android.com/reference/android/speech/tts/TextToSpeechService
 * https://developer.android.com/reference/android/speech/tts/SynthesisCallback
 * [onSynthesizeText][android.speech.tts.TextToSpeechService.onSynthesizeText] must call
 * [SynthesisCallback.done] even after [SynthesisCallback.error], must not retain the callback,
 * and must not stream PCM after an error. This helper never calls [SynthesisCallback.start]
 * or [SynthesisCallback.audioAvailable].
 *
 * Used when the bundled voice is turned off or deleted, the model is missing, language is
 * unsupported, or owner-voice init / synthesis throws. The service must return an error,
 * not crash, and must not fall back to another engine (that fallback is in-app only).
 */
object ClonedVoiceTtsRejection {

    /** Default when the bundled voice is unavailable (off, deleted, or not installed). */
    @JvmField
    val synthesisErrorCode: Int = TextToSpeech.ERROR_NOT_INSTALLED_YET

    /**
     * Reject [callback] with [errorCode] and then [SynthesisCallback.done].
     * Never produces audio. Does not retain [callback].
     */
    fun reject(callback: SynthesisCallback, errorCode: Int = synthesisErrorCode) {
        callback.error(errorCode)
        callback.done()
    }
}
