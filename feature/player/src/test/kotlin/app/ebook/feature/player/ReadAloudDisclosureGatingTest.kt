// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.tts.BundledVoiceState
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

    @Test fun explainerAndMediaStringsMatchPublicDisclosure() {
        val xml = stringsXml().readText()
        assertEquals("Narrator (AI cloned voice)", stringValue(xml, "read_aloud_explainer_headline"))
        assertEquals(
            "Books are read by an AI-generated synthetic voice. It was cloned with the speaker's consent. Your lock screen and media controls show “Narrator (AI cloned voice)” so anyone listening knows it isn't a recording of a person.",
            stringValue(xml, "read_aloud_explainer_body"),
        )
        assertEquals("Got it", stringValue(xml, "read_aloud_explainer_got_it"))
        assertEquals("Narrator (AI cloned voice)", stringValue(xml, "read_aloud_disclosure_ai_voice"))
        assertEquals(
            "Books are read by an AI-generated synthetic voice, cloned with the speaker's consent.",
            stringValue(xml, "read_aloud_settings_voice_supporting"),
        )
        assertTrue(stringValue(xml, "read_aloud_settings_use_bundled_voice").contains("narrator"))
        assertFalse(stringValue(xml, "read_aloud_settings_use_bundled_voice").lowercase().contains("candidate"))
        assertFalse(stringValue(xml, "read_aloud_settings_use_bundled_voice").lowercase().contains("natural"))
        assertFalse(stringValue(xml, "read_aloud_settings_delete_voice_body").lowercase().contains("quality"))
        assertFalse(xml.lowercase().contains("candidate"))
        assertEquals("Device voice", stringValue(xml, "read_aloud_disclosure_device_voice"))
        assertEquals("%1\$s · %2\$s", stringValue(xml, "read_aloud_media_subtitle_with_chapter"))
        assertEquals(
            "%1\$s, %2\$s",
            stringValue(xml, "read_aloud_media_content_description_with_chapter"),
        )
    }

    @Test fun settingsCopyNamesTheNarratorWithoutQualityOrSizeClaims() {
        val xml = stringsXml().readText()
        assertEquals(
            "Books are read by an AI-generated synthetic voice, cloned with the speaker's consent.",
            stringValue(xml, "read_aloud_settings_voice_supporting"),
        )
        assertEquals(
            "Other apps can use it too, from your phone’s text-to-speech settings, where it’s listed as “Narrator (AI cloned voice).”",
            stringValue(xml, "read_aloud_settings_other_apps"),
        )
        assertEquals(
            "Use the narrator (AI cloned voice)",
            stringValue(xml, "read_aloud_settings_use_bundled_voice"),
        )
        assertEquals(
            "This app uses the device voice. It’s still listed as “Narrator (AI cloned voice).” Other apps that ask for it are told it isn’t available.",
            stringValue(xml, "read_aloud_settings_use_bundled_voice_off"),
        )
        assertEquals(
            "The narrator has been removed from this device.",
            stringValue(xml, "read_aloud_settings_voice_removed"),
        )
        assertEquals(
            "It still appears in your phone’s text-to-speech list as “Narrator (AI cloned voice).” Other apps that ask for it are told it isn’t available.",
            stringValue(xml, "read_aloud_settings_voice_removed_still_listed"),
        )
        assertEquals("Restore the voice", stringValue(xml, "read_aloud_settings_restore_voice"))
        val deleteBody = stringValue(xml, "read_aloud_settings_delete_voice_body")
        assertTrue(deleteBody.contains("about 64 MB"), deleteBody)
        assertFalse(deleteBody.contains("63.5"), deleteBody)
        assertFalse(xml.contains("Uses the device voice instead."))
        assertFalse(xml.contains("63.5"))
        assertFalse(xml.lowercase().contains("candidate"))
        for (name in listOf(
            "read_aloud_settings_voice_supporting",
            "read_aloud_settings_other_apps",
            "read_aloud_settings_use_bundled_voice",
            "read_aloud_settings_use_bundled_voice_off",
            "read_aloud_settings_voice_removed",
            "read_aloud_settings_voice_removed_still_listed",
            "read_aloud_settings_delete_voice_body",
            "read_aloud_explainer_body",
        )) {
            val value = stringValue(xml, name).lowercase()
            assertFalse(value.contains("natural"), name)
            assertFalse(value.contains("quality"), name)
            assertFalse(value.contains("realistic"), name)
            assertFalse(value.contains("indistinguishable"), name)
            assertFalse(value.contains("sounds like"), name)
        }
    }

    @Test fun otherAppsLineIsHiddenWhenTheVoiceIsOffOrRemoved() {
        assertTrue(showsOtherAppsLine(BundledVoiceState(enabled = true, deleted = false)))
        assertTrue(showsOtherAppsLine(BundledVoiceState()))
        assertFalse(showsOtherAppsLine(BundledVoiceState(enabled = false, deleted = false)))
        assertFalse(showsOtherAppsLine(BundledVoiceState(enabled = true, deleted = true)))
        assertFalse(showsOtherAppsLine(BundledVoiceState(enabled = false, deleted = true)))
    }

    @Test fun explainerSheetScrollsAtLargeFontAndKeepsATalkBackHeading() {
        val source = uiSource().readText()
        assertTrue(source.contains("verticalScroll"))
        assertTrue(source.contains("heading()"))
        assertFalse(source.contains(".height("))
        assertFalse(source.contains("requiredHeight"))
        assertFalse(source.contains("maxLines"))
    }

    private fun stringsXml(): File = moduleFile(
        "src/main/res/values/strings.xml",
        "feature/player/src/main/res/values/strings.xml",
    )

    private fun uiSource(): File = moduleFile(
        "src/main/kotlin/app/ebook/feature/player/ReadAloudDisclosureUi.kt",
        "feature/player/src/main/kotlin/app/ebook/feature/player/ReadAloudDisclosureUi.kt",
    )

    private fun moduleFile(vararg relative: String): File {
        val candidates = relative.map { File(it) } + relative.map { File("..", it) }
        return candidates.firstOrNull { it.isFile }
            ?: error("${relative.first()} not found from ${System.getProperty("user.dir")}")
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
