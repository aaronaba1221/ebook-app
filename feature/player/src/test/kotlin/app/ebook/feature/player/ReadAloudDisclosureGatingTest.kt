// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.tts.ReadAloudVoiceKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ReadAloudDisclosureGatingTest {

    @Test fun clonedPlaybackIsBlockedUntilGotIt() {
        assertFalse(
            ReadAloudDisclosurePreferences.mayStartPlayback(
                explainerDismissed = false,
                voiceKind = ReadAloudVoiceKind.CLONED,
            ),
        )
        assertTrue(
            ReadAloudDisclosurePreferences.mayStartPlayback(
                explainerDismissed = true,
                voiceKind = ReadAloudVoiceKind.CLONED,
            ),
        )
    }

    @Test fun nonClonedPlaybackDoesNotWaitForTheExplainer() {
        for (kind in listOf(ReadAloudVoiceKind.KOKORO, ReadAloudVoiceKind.SYSTEM)) {
            assertTrue(
                ReadAloudDisclosurePreferences.mayStartPlayback(
                    explainerDismissed = false,
                    voiceKind = kind,
                ),
                kind.name,
            )
            assertFalse(
                ReadAloudDisclosurePreferences.shouldShowExplainer(
                    explainerDismissed = false,
                    voiceKind = kind,
                ),
                kind.name,
            )
        }
    }

    @Test fun syntheticEnginesShowTheAiVoiceLabel() {
        assertTrue(showsAiVoiceDisclosure(true))
        assertFalse(showsAiVoiceDisclosure(false))
        assertFalse(showsAiVoiceDisclosure(null))
    }

    @Test fun explainerAndMediaStringsMatchWrenCopy() {
        val xml = stringsXml().readText()
        assertEquals("Read in your AI voice", stringValue(xml, "read_aloud_explainer_headline"))
        assertEquals(
            "Books are read aloud by an AI copy of your voice. Your lock screen and media controls show “AI voice” so anyone listening knows it isn't a recording.",
            stringValue(xml, "read_aloud_explainer_body"),
        )
        assertEquals("Got it", stringValue(xml, "read_aloud_explainer_got_it"))
        assertEquals("AI voice", stringValue(xml, "read_aloud_disclosure_ai_voice"))
        assertEquals(
            "Books are read aloud by an AI copy of your voice.",
            stringValue(xml, "read_aloud_settings_voice_supporting"),
        )
        assertTrue(stringValue(xml, "read_aloud_settings_use_bundled_voice").contains("AI voice"))
        assertFalse(stringValue(xml, "read_aloud_settings_use_bundled_voice").lowercase().contains("natural"))
        assertFalse(stringValue(xml, "read_aloud_settings_delete_voice_body").lowercase().contains("quality"))
        assertEquals("Device voice", stringValue(xml, "read_aloud_disclosure_device_voice"))
        assertEquals("%1\$s · %2\$s", stringValue(xml, "read_aloud_media_subtitle_with_chapter"))
        assertEquals(
            "%1\$s, %2\$s",
            stringValue(xml, "read_aloud_media_content_description_with_chapter"),
        )
        assertEquals(
            "Books are read aloud by an AI copy of your voice.",
            stringValue(xml, "read_aloud_settings_voice_supporting"),
        )
    }

    private fun stringsXml(): File {
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("feature/player/src/main/res/values/strings.xml"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("feature/player strings.xml not found from ${System.getProperty("user.dir")}")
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
