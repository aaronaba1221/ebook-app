// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClonedVoiceTtsLanguageTest {

    @Test
    fun enUsIsCountryAvailableWhenUsable() {
        assertEquals(
            TextToSpeech.LANG_COUNTRY_AVAILABLE,
            ClonedVoiceTtsLanguage.availability("eng", "USA", "", usable = true),
        )
        assertEquals(
            TextToSpeech.LANG_COUNTRY_AVAILABLE,
            ClonedVoiceTtsLanguage.availability("en", "US", null, usable = true),
        )
        assertEquals(
            TextToSpeech.LANG_COUNTRY_AVAILABLE,
            ClonedVoiceTtsLanguage.availability("eng", "", "", usable = true),
        )
    }

    @Test
    fun otherEnglishCountriesAreLanguageAvailableWhenUsable() {
        assertEquals(
            TextToSpeech.LANG_AVAILABLE,
            ClonedVoiceTtsLanguage.availability("eng", "GBR", "", usable = true),
        )
    }

    @Test
    fun nonEnglishIsNotSupportedEvenWhenUsable() {
        assertEquals(
            TextToSpeech.LANG_NOT_SUPPORTED,
            ClonedVoiceTtsLanguage.availability("fra", "FRA", "", usable = true),
        )
        assertEquals(
            TextToSpeech.LANG_NOT_SUPPORTED,
            ClonedVoiceTtsLanguage.availability("de", "DE", "", usable = true),
        )
    }

    @Test
    fun englishIsMissingDataWhenTheVoiceIsUnusable() {
        assertEquals(
            TextToSpeech.LANG_MISSING_DATA,
            ClonedVoiceTtsLanguage.availability("eng", "USA", "", usable = false),
        )
        assertEquals(
            TextToSpeech.LANG_MISSING_DATA,
            ClonedVoiceTtsLanguage.availability("en", "US", "", usable = false),
        )
    }

    @Test
    fun defaultLanguageIsEngUsa() {
        assertEquals(listOf("eng", "USA", ""), ClonedVoiceTtsLanguage.defaultLanguage.toList())
    }

    @Test
    fun knownVoiceNameIsOwnerVoice() {
        assertTrue(ClonedVoiceTtsLanguage.isKnownVoiceName("owner-voice"))
        assertTrue(ClonedVoiceTtsLanguage.isKnownVoiceName("Owner-Voice"))
        assertFalse(ClonedVoiceTtsLanguage.isKnownVoiceName("eng-USA"))
        assertFalse(ClonedVoiceTtsLanguage.isKnownVoiceName(null))
    }

    @Test
    fun sampleTextIsEnglishOnlyAndMakesNoQualityClaim() {
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText(null, null))
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText("eng", "USA"))
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText("en", "GB"))
        assertNull(ClonedVoiceTtsLanguage.sampleText("fra", "FRA"))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("natural", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("quality", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("best", ignoreCase = true))
    }
}
