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
 * Opening a long PDF is the catalog read, not a bitmap per page.
 * The middle of the file is padding so a full-file render would be much slower
 * than the head-and-tail outline this import uses.
 */
class PdfImportTimingTest {
    @TempDir
    lateinit var temp: Path

    @Test fun threeHundredPagesAreOpenableFromTheCatalog() {
        val file = File(temp.toFile(), "long.pdf")
        file.writeBytes(catalogPdf(pages = 320, padding = 2 * 1024 * 1024))
        val started = System.nanoTime()
        val outline = PdfSketch.outline(file)
        val openable = PdfImportPlan.openable(outline.pageCount)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(320, outline.pageCount)
        assertEquals(300, outline.widthPt)
        assertEquals(400, outline.heightPt)
        assertTrue(openable)
        assertTrue(PdfImportPlan.COPY_BUFFER >= 256 * 1024)
        assertTrue(elapsedMs < 2_000, "first openable decision took ${elapsedMs}ms")
        println("pdf-openable ms=$elapsedMs pages=${outline.pageCount} of ${file.length()} bytes")
    }

    @Test fun watchdogTripsWhenAPageDoesNotAdvance() {
        val start = 1_000L
        assertTrue(PdfImportPlan.stalled(start, start + PdfImportPlan.WATCHDOG_MS))
        assertTrue(!PdfImportPlan.stalled(start, start + PdfImportPlan.WATCHDOG_MS - 1))
        assertEquals("Copying 12 MB/80 MB", PdfImportPlan.copyLabel(12L * 1024 * 1024, 80L * 1024 * 1024))
        assertTrue(PdfImportPlan.busy("Copying 1 KB/2 MB"))
        assertTrue(!PdfImportPlan.busy("Couldn't open the pages in that PDF."))
    }
}

private fun catalogPdf(pages: Int, padding: Int): ByteArray {
    val kids = (3..pages + 2).joinToString(" ") { "$it 0 R" }
    val body = StringBuilder("%PDF-1.4\n")
    body.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
    body.append("2 0 obj\n<< /Type /Pages /Count $pages /Kids [$kids] >>\nendobj\n")
    for (n in 3..pages + 2) {
        body.append("$n 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>\nendobj\n")
    }
    body.append("9 0 obj\n<< /Length $padding >>\nstream\n")
    val head = body.toString().toByteArray(Charsets.ISO_8859_1)
    val pad = ByteArray(padding) { ' ' .code.toByte() }
    val tail = "\nendstream\nendobj\ntrailer << /Root 1 0 R >>\n%%EOF\n".toByteArray(Charsets.ISO_8859_1)
    return head + pad + tail
}
