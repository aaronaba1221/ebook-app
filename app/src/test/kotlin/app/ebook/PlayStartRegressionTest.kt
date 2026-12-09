// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.core.model.NarrationSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlayStartRegressionTest {
    @Test fun playOnAFreshPdfPageStartsAtTheTopAndATapDoesNot() {
        // WHY: Play on a page that was just turned starts at the top. A tap still starts at the tapped word, even on that fresh page.
        assertEquals(0, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = true, freshPage = true, onPage = 900))
        assertEquals(900, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = false, freshPage = true, onPage = 900))
        assertEquals(900, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = true, freshPage = false, onPage = 900))
        assertEquals(12, PdfSpeakOffset.chars(NarrationSource.TAP_WORD, fromStart = true, freshPage = true, onPage = 12))
        assertEquals(0, PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = true, freshPage = true, onPage = 0))
        assertEquals(1, PdfSpeakOffset.chars(NarrationSource.TAP_WORD, fromStart = true, freshPage = true, onPage = 1))
        assertNull(PdfSpeakOffset.chars(NarrationSource.PLAY_BUTTON, fromStart = false, freshPage = false, onPage = 0))
        assertEquals(4, PdfSpeakOffset.chars(null, fromStart = true, freshPage = true, onPage = 4))
    }
}
