// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.ocr.pdf.DocumentTextVerdict
import app.ebook.ocr.pdf.PdfPageTextSample
import app.ebook.ocr.pdf.PdfTextLayerGate
import app.ebook.ocr.pdf.PdfTextProbe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PdfTextPlanTest {
    @Test fun textLayerStaysEmbeddedAndDoesNotCallOcr() {
        val probe = FakeProbe(
            listOf(PdfPageTextSample(0, "This is a real paragraph of a book with plenty of letters.", 300f, 400f)),
        )
        val plan = runBlocking { PdfTextPlanBuilder.build(probe) }
        assertEquals(DocumentTextVerdict.HAS_TEXT, plan.verdict)
        assertEquals(PdfTextLayerGate.PageSource.EMBEDDED_TEXT, plan.sources.single())
        val spoken = PdfTextPlanBuilder.speakable(plan, emptyMap())
        assertTrue(spoken.contains("real paragraph"))
        assertFalse(probe.sampled.isEmpty())
    }

    @Test fun scannedPageIsRoutedToOcrText() {
        val probe = FakeProbe(listOf(PdfPageTextSample(0, "", 300f, 400f, imageCoverage = 1f)))
        val plan = runBlocking { PdfTextPlanBuilder.build(probe) }
        assertEquals(DocumentTextVerdict.SCANNED_NO_TEXT, plan.verdict)
        assertEquals(PdfTextLayerGate.PageSource.OCR, plan.sources.single())
        val spoken = PdfTextPlanBuilder.speakable(plan, mapOf(0 to "Words from the scan."))
        assertEquals("Words from the scan.", spoken)
        assertFalse(spoken.contains("embedded"))
    }

    private class FakeProbe(private val pages: List<PdfPageTextSample>) : PdfTextProbe {
        val sampled = mutableListOf<Int>()
        override val pageCount: Int = pages.size
        override suspend fun sample(pageIndex: Int): PdfPageTextSample {
            sampled += pageIndex
            return pages[pageIndex]
        }
    }
}
