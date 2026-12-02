// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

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
        val sample = "This is a sample of the narrator, an AI-generated synthetic voice."
        assertEquals(sample, ClonedVoiceTtsLanguage.SAMPLE_TEXT)
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText(null, null))
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText("eng", "USA"))
        assertEquals(ClonedVoiceTtsLanguage.SAMPLE_TEXT, ClonedVoiceTtsLanguage.sampleText("en", "GB"))
        assertNull(ClonedVoiceTtsLanguage.sampleText("fra", "FRA"))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("natural", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("quality", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("best", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("realistic", ignoreCase = true))
        assertFalse(ClonedVoiceTtsLanguage.SAMPLE_TEXT.contains("sounds like", ignoreCase = true))
        val xml = ttsStrings().readText()
        assertEquals(sample, stringValue(xml, "tts_sample_text"))
        assertEquals("Narrator (AI cloned voice)", stringValue(xml, "tts_engine_label"))
        assertFalse(xml.contains("Owner voice (candidate)"))
        assertFalse(xml.contains("63.5"))
    }

    private fun ttsStrings(): File {
        val relative = "src/main/res/values/strings.xml"
        val candidates = listOf(File(relative), File("tts", relative), File("../tts", relative))
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").canonicalPath}")
    }

    private fun stringValue(xml: String, name: String): String {
        val match = Regex(
            """<string name="$name">(.*?)</string>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(xml) ?: error("missing string $name")
        return match.groupValues[1]
            .replace("\\'", "'")
            .replace("\\n", "\n")
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }
}
