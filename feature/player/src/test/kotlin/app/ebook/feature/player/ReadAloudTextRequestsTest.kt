// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadAloudTextRequestsTest {
    @Test fun splitsBookTextIntoUtterancesTheSpeechEngineCanSpeak() {
        val requests = ReadAloudTextRequests.requests("It was late. The dock was quiet.")
        assertEquals(listOf("It was late.", "The dock was quiet."), requests.map { it.text })
        assertTrue(requests.all { it.utteranceId.startsWith("book-") })
    }

    @Test fun blankTextDoesNotStartPlayback() {
        assertTrue(ReadAloudTextRequests.requests("   \n").isEmpty())
    }

    @Test fun locateKeepsTheNormalisedMapAndSnapsWhitespace() {
        val text = "Hello world. Next."
        val plan = ReadAloudTextRequests.plan(text)
        assertTrue(plan.utterances.isNotEmpty())
        val hello = ReadAloudTextRequests.locate(plan, 0)
        assertEquals(0, hello?.first)
        assertEquals(0, hello?.second)
        val gap = text.indexOf(' ')
        val snapped = ReadAloudTextRequests.locate(plan, gap)
        assertEquals(0, snapped?.first)
        assertTrue((snapped?.second ?: 0) > 0)
        val back = ReadAloudTextRequests.plainWord(plan, 0, app.ebook.core.model.TextRange(0, 5))
        assertEquals("Hello", text.substring(back!!.start, back.end))
    }

    @Test fun playBlockedReasonIsVisible() {
        assertEquals(
            "Checking the voice notice…",
            ReadAloudDisclosurePreferences.playbackBlockReason(null, app.ebook.tts.ReadAloudVoiceKind.SYSTEM),
        )
        assertEquals(
            "Tap Got it on the AI voice notice, then play.",
            ReadAloudDisclosurePreferences.playbackBlockReason(false, app.ebook.tts.ReadAloudVoiceKind.CLONED),
        )
        assertEquals(null, ReadAloudDisclosurePreferences.playbackBlockReason(false, app.ebook.tts.ReadAloudVoiceKind.SYSTEM))
        assertEquals(null, ReadAloudDisclosurePreferences.playbackBlockReason(true, app.ebook.tts.ReadAloudVoiceKind.CLONED))
    }
}
