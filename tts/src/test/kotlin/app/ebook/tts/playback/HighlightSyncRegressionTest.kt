// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HighlightSyncRegressionTest {
    @Test fun theHighlightStaysOnTheWordInsideTheSpokenSentence() {
        // WHY: the pill and the underline follow the word the voice is in. A word offset from the previous sentence is discarded.
        val start = 14
        val end = 28
        assertEquals(start, HighlightSync.displayOffset(start, end, wordStart = null))
        assertEquals(16, HighlightSync.displayOffset(start, end, wordStart = 16))
        assertEquals(end - 1, HighlightSync.displayOffset(start, end, wordStart = end - 1))
        assertEquals(start, HighlightSync.displayOffset(start, end, wordStart = 2))
        assertEquals(start, HighlightSync.displayOffset(start, end, wordStart = end))
    }
}
