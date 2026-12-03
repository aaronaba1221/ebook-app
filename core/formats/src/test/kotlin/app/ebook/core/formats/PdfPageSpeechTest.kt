// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PdfPageSpeechTest {
    private val pages = listOf("Page one speaks.", "", "Scanned words.")

    @Test fun playUsesOnlyTheCurrentPage() {
        val cue = PdfPageSpeech.play(pages, 0)
        assertEquals(0, cue.page)
        assertEquals("Page one speaks.", cue.text)
        assertNull(cue.message)
        assertEquals(PdfPageSpeech.EMPTY_MESSAGE, PdfPageSpeech.play(pages, 1).message)
        assertEquals("", PdfPageSpeech.play(pages, 1).text)
    }

    @Test fun offsetsMapBackToThePageThatWasSpoken() {
        assertEquals(0, PdfPageSpeech.offsetOf(pages, 0))
        val second = PdfPageSpeech.offsetOf(pages, 2)
        assertEquals(2, PdfPageSpeech.pageAt(pages, second))
        assertEquals(2, PdfPageSpeech.pageAt(pages, second + 3))
        assertEquals(0, PdfPageSpeech.pageAt(pages, 0))
    }

    @Test fun finishingAPageAdvancesAndTheLastPageStops() {
        val next = PdfPageSpeech.afterPage(pages, 0)
        assertEquals(1, next?.page)
        assertEquals(PdfPageSpeech.EMPTY_MESSAGE, next?.message)
        val spoken = PdfPageSpeech.afterPage(pages, 1)
        assertEquals("Scanned words.", spoken?.text)
        assertNull(PdfPageSpeech.afterPage(pages, 2))
    }
}
