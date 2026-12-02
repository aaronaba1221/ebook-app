// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReadAloudMediaCopyTest {

    @Test fun clonedVoiceWithChapterPutsDisclosureFirstAndUsesMiddleDot() {
        val labels = ReadAloudMediaCopy.labels(ReadAloudVoiceKind.CLONED, "Chapter 3")
        assertEquals("Narrator (AI cloned voice) · Chapter 3", labels.subtitle)
        assertEquals("Narrator (AI cloned voice), Chapter 3", labels.contentDescription)
        assertEquals(true, labels.subtitle.startsWith(ReadAloudMediaCopy.AI_VOICE))
        assertEquals('\u00B7', labels.subtitle[ReadAloudMediaCopy.AI_VOICE.length + 1])
    }

    @Test fun kokoroUsesTheSameAiVoiceDisclosure() {
        val labels = ReadAloudMediaCopy.labels(ReadAloudVoiceKind.KOKORO, "Chapter 3")
        assertEquals("Narrator (AI cloned voice) · Chapter 3", labels.subtitle)
        assertEquals("Narrator (AI cloned voice), Chapter 3", labels.contentDescription)
    }

    @Test fun noChapterTitleIsJustTheDisclosure() {
        assertEquals(
            ReadAloudMediaLabels("Narrator (AI cloned voice)", "Narrator (AI cloned voice)"),
            ReadAloudMediaCopy.labels(ReadAloudVoiceKind.CLONED, null),
        )
        assertEquals(
            ReadAloudMediaLabels("Narrator (AI cloned voice)", "Narrator (AI cloned voice)"),
            ReadAloudMediaCopy.labels(ReadAloudVoiceKind.KOKORO, "   "),
        )
    }

    @Test fun systemTtsUsesDeviceVoiceAndSameSeparators() {
        val withChapter = ReadAloudMediaCopy.labels(ReadAloudVoiceKind.SYSTEM, "Chapter 3")
        assertEquals("Device voice · Chapter 3", withChapter.subtitle)
        assertEquals("Device voice, Chapter 3", withChapter.contentDescription)
        assertEquals(
            ReadAloudMediaLabels("Device voice", "Device voice"),
            ReadAloudMediaCopy.labels(ReadAloudVoiceKind.SYSTEM, null),
        )
    }
}
