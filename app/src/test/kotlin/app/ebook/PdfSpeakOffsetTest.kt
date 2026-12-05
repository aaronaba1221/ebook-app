// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.core.model.NarrationSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PdfSpeakOffsetTest {
    @Test fun aTappedWordKeepsItsOffset() {
        assertEquals(746, PdfSpeakOffset.chars(NarrationSource.TAP_WORD, fromStart = true, freshPage = true, onPage = 746))
        assertEquals(568, PdfSpeakOffset.chars(NarrationSource.TAP_WORD, fromStart = true, freshPage = false, onPage = 568))
    }

    @Test fun playOnAFreshPageStartsAtTheTop() {
        assertEquals(0, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = true, freshPage = true, onPage = 746))
        assertEquals(746, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = false, freshPage = false, onPage = 746))
    }
}
