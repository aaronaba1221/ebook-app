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
}
