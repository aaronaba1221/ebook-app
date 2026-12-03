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
        val blank = PdfPageSpeech.play(listOf(""), 0)
        assertEquals(PdfPageSpeech.EMPTY_MESSAGE, blank.message)
        assertEquals("", blank.text)
    }

    @Test fun offsetsMapBackToThePageThatWasSpoken() {
        assertEquals(0, PdfPageSpeech.offsetOf(pages, 0))
        val second = PdfPageSpeech.offsetOf(pages, 2)
        assertEquals(2, PdfPageSpeech.pageAt(pages, second))
        assertEquals(2, PdfPageSpeech.pageAt(pages, second + 3))
        assertEquals(0, PdfPageSpeech.pageAt(pages, 0))
    }

    @Test fun aBlankPageIsSkippedAndTheEndStops() {
        val skipped = PdfPageSpeech.afterPage(pages, 0)
        assertEquals(2, skipped?.page)
        assertEquals("Scanned words.", skipped?.text)
        assertEquals(PdfPageSpeech.EMPTY_MESSAGE, skipped?.message)
        assertNull(PdfPageSpeech.afterPage(pages, 2))
        val started = PdfPageSpeech.play(pages, 1)
        assertEquals(2, started.page)
        assertEquals("Scanned words.", started.text)
    }
}
