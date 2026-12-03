// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * A 300-page PDF must be openable after the first screen of pages, not after
 * every page is painted. Framework PdfRenderer is native, so this measures the
 * decision and the catalog read, which is the work before the first bitmap.
 */
class PdfImportTimingTest {
    @TempDir
    lateinit var temp: Path

    @Test fun threeHundredPagesAreOpenableAfterThree() {
        val file = File(temp.toFile(), "long.pdf")
        file.writeBytes(catalogPdf(300))
        val started = System.nanoTime()
        val sketch = PdfSketch.read(file)
        val openable = PdfImportPlan.openableCount(sketch.pageCount)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(300, sketch.pageCount)
        assertEquals(3, openable)
        assertEquals("Importing 12/340", PdfImportPlan.label(12, 340))
        assertTrue(elapsedMs < 2_000, "first openable decision took ${elapsedMs}ms")
        println("pdf-openable ms=$elapsedMs pages=$openable of ${sketch.pageCount}")
    }

    @Test fun watchdogTripsWhenAPageDoesNotAdvance() {
        val start = 1_000L
        assertTrue(PdfImportPlan.stalled(start, start + PdfImportPlan.WATCHDOG_MS))
        assertTrue(!PdfImportPlan.stalled(start, start + PdfImportPlan.WATCHDOG_MS - 1))
    }
}

private fun catalogPdf(pages: Int): ByteArray {
    val kids = (3..pages + 2).joinToString(" ") { "$it 0 R" }
    val body = StringBuilder("%PDF-1.4\n")
    body.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
    body.append("2 0 obj\n<< /Type /Pages /Count $pages /Kids [$kids] >>\nendobj\n")
    for (n in 3..pages + 2) {
        body.append("$n 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>\nendobj\n")
    }
    body.append("trailer << /Root 1 0 R >>\n%%EOF\n")
    return body.toString().toByteArray(Charsets.ISO_8859_1)
}
