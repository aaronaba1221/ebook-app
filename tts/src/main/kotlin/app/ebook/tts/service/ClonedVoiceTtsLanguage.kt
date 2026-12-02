// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech

/**
 * Language and voice-name contract for [ClonedVoiceTtsService].
 *
 * The bundled owner voice is English (United States) only. The framework calls
 * [android.speech.tts.TextToSpeechService.onIsLanguageAvailable] with ISO-3 codes
 * (`eng`, `USA`); two-letter aliases are accepted as a defensive fallback.
 *
 * This is not a quality claim. The voice remains a candidate.
 */
object ClonedVoiceTtsLanguage {
    const val ISO3_LANGUAGE = "eng"
    const val ISO3_COUNTRY = "USA"
    const val ISO2_LANGUAGE = "en"
    const val ISO2_COUNTRY = "US"

    /** Voice name advertised to [android.speech.tts.TextToSpeechService.onGetVoices]. */
    const val VOICE_NAME = "owner-voice"

    /** Locale tag used by `CHECK_TTS_DATA` (`EXTRA_AVAILABLE_VOICES`). */
    const val CHECK_VOICE_NAME = "eng-USA"

    val defaultLanguage: Array<String> = arrayOf(ISO3_LANGUAGE, ISO3_COUNTRY, "")

    fun isEnglish(lang: String?): Boolean {
        val value = lang?.trim().orEmpty()
        return value.equals(ISO3_LANGUAGE, ignoreCase = true) ||
            value.equals(ISO2_LANGUAGE, ignoreCase = true)
    }

    fun isUnitedStates(country: String?): Boolean {
        val value = country?.trim().orEmpty()
        return value.isEmpty() ||
            value.equals(ISO3_COUNTRY, ignoreCase = true) ||
            value.equals(ISO2_COUNTRY, ignoreCase = true)
    }

    /**
     * [TextToSpeech.LANG_NOT_SUPPORTED] for a non-English request.
     * [TextToSpeech.LANG_MISSING_DATA] when the request is English but [usable] is false
     * (voice turned off or deleted in Settings, model missing, or init unavailable).
     * Otherwise [TextToSpeech.LANG_COUNTRY_AVAILABLE] for en-US (or bare English) and
     * [TextToSpeech.LANG_AVAILABLE] for other English countries.
     */
    fun availability(lang: String?, country: String?, variant: String?, usable: Boolean): Int {
        if (!isEnglish(lang)) return TextToSpeech.LANG_NOT_SUPPORTED
        if (!usable) return TextToSpeech.LANG_MISSING_DATA
        return if (isUnitedStates(country)) {
            TextToSpeech.LANG_COUNTRY_AVAILABLE
        } else {
            TextToSpeech.LANG_AVAILABLE
        }
    }

    fun isKnownVoiceName(voiceName: String?): Boolean =
        voiceName?.trim().equals(VOICE_NAME, ignoreCase = true)

    /**
     * Sample sentence for `GET_SAMPLE_TEXT` / listen-in-settings.
     * Must match `tts_sample_text`. Names the speaker. Not a quality claim.
     */
    const val SAMPLE_TEXT = "This is a sample of the narrator, an AI-generated synthetic voice."

    fun sampleText(lang: String?, country: String?, variant: String? = null): String? {
        if (lang.isNullOrBlank()) return SAMPLE_TEXT
        return if (isEnglish(lang)) SAMPLE_TEXT else null
    }
}
