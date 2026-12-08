// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ClonedVoiceTtsManifestTest {

    @Test
    fun serviceIsEnabledAndExportedWithTtsActionAndMetadata() {
        val xml = moduleFile("src/main/AndroidManifest.xml").readText()
        assertTrue(xml.contains("""android:name=".service.ClonedVoiceTtsService""""))
        assertTrue(xml.contains("""android:exported="true""""))
        assertTrue(xml.contains("""android:enabled="true""""))
        assertFalse(xml.contains("""android:enabled="false""""))
        val service = xml.substringAfter("""android:name=".service.ClonedVoiceTtsService"""")
            .substringBefore("</service>")
        val filter = service.substringAfter("<intent-filter>").substringBefore("</intent-filter>")
        assertTrue(filter.contains("android.intent.action.TTS_SERVICE"))
        assertTrue(filter.contains("android.intent.category.DEFAULT"))
        assertTrue(xml.contains("""android:resource="@xml/tts_engine""""))
        assertTrue(xml.contains("android.speech.tts.engine.CHECK_TTS_DATA"))
        assertTrue(xml.contains("android.speech.tts.engine.GET_SAMPLE_TEXT"))
        assertTrue(xml.contains(".service.CheckVoiceDataActivity"))
        assertTrue(xml.contains(".service.GetSampleTextActivity"))
        assertTrue(xml.contains("""android:label="@string/tts_engine_label""""))
    }

    @Test
    fun engineLabelIsAaronVoiceAndSampleTextNamesAnAiCopy() {
        val xml = moduleFile("src/main/res/values/strings.xml").readText()
        assertTrue(xml.contains("""<string name="tts_engine_label">Narrator (AI cloned voice)</string>"""))
        assertFalse(xml.contains("Owner voice (candidate)"))
        assertTrue(
            xml.contains(
                "<string name=\"tts_sample_text\">This is a sample of the narrator, an AI-generated synthetic voice.</string>",
            ),
        )
        assertFalse(xml.contains("This is a sample of the owner voice."))
    }

    @Test
    fun engineMetadataPointsAtTheSettingsActivity() {
        val xml = moduleFile("src/main/res/xml/tts_engine.xml").readText()
        assertTrue(xml.contains("<tts-engine"))
        assertTrue(xml.contains("""android:settingsActivity="app.ebook.TtsEngineSettingsActivity""""))
    }

    private fun moduleFile(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("tts", relative),
            File("../tts", relative),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not find $relative from cwd=${File(".").canonicalPath}")
    }
}
