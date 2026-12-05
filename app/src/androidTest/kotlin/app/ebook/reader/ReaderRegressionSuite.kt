// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.ebook.feature.reader.ReadingMode
import app.ebook.feature.reader.ReaderLayout
import app.ebook.feature.reader.WordTap
import app.ebook.importing.PlatformPdfPages
import app.ebook.importing.pdfInk
import app.ebook.testlog.TestJournal
import app.ebook.testlog.TestMatch
import app.ebook.testlog.TestVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * One pass CI can run later on a device or emulator.
 * EPUB tap location, scroll-by-default, a text PDF and a marked page, and the test-log verdicts.
 */
@RunWith(AndroidJUnit4::class)
class ReaderRegressionSuite {
    @Test fun scrollIsTheDefaultForReflowableText() {
        assertEquals(ReaderLayout.SCROLL, ReadingMode.opening(true, null, null))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(true, "PAGED", null))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(false, null, null))
    }

    @Test fun aRepeatedWordFarDownTheChapterIsNotTheFirstCopy() {
        val head = "the opening word. "
        val filler = "padding word. ".repeat(80)
        val tail = "the scrolled word sits on the later page."
        val chapter = head + filler + tail
        val context = "the scrolled word"
        val at = WordTap.locate(chapter, context, context.indexOf("scrolled"), near = 0)
        assertEquals(chapter.indexOf("scrolled"), at)
        assertTrue(at!! > head.length)
    }

    @Test fun textAndMarkedPdfPagesAreNotBlank() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val text = File(context.cacheDir, "regression-text.pdf")
        val marked = File(context.cacheDir, "regression-marked.pdf")
        text.writeBytes(textPdf(listOf("Alpha on page one is visible.", "Beta on page two is visible.")))
        marked.writeBytes(boxPdf())
        val first = PlatformPdfPages.renderBitmap(text, 0, 600)
        val second = PlatformPdfPages.renderBitmap(text, 1, 600)
        val ink = PlatformPdfPages.renderBitmap(marked, 0, 600)
        assertNotNull(first)
        assertNotNull(second)
        assertNotNull(ink)
        assertTrue("text page 0 blank", pdfInk(first!!) > 0)
        assertTrue("text page 1 blank", pdfInk(second!!) > 0)
        assertTrue("marked page blank", pdfInk(ink!!) > 0)
    }

    @Test fun fastCommandsDoNotThrowAndTheLastVerdictStands() {
        val journal = TestJournal(timeoutMs = 60_000)
        repeat(50) { step ->
            val offset = step % 3
            journal.event("seek", "step=$step", "start at offset $offset", "started at offset $offset")
        }
        journal.event("play", "", "start at offset 2", "started at offset 2")
        assertEquals(TestVerdict.OK, journal.events().last().verdict)
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("start at offset 2", "started at offset 0"))
    }
}

private fun textPdf(pages: List<String>): ByteArray = pdf(
    pages.map { text ->
        "BT /F1 18 Tf 72 720 Td (${text.replace("(", "").replace(")", "")}) Tj ET"
    },
)

private fun boxPdf(): ByteArray = pdf(listOf("0 0 0 rg 80 400 200 200 re f"))

private fun pdf(streams: List<String>): ByteArray {
    val objects = mutableListOf<ByteArray>()
    fun add(body: String) {
        objects += body.toByteArray()
    }
    val fontId = 3
    val pageIds = mutableListOf<Int>()
    add("") // placeholder catalog filled after we know the pages object id
    add("") // pages
    add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    streams.forEach { stream ->
        val contentId = objects.size + 2
        pageIds += objects.size + 1
        add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents $contentId 0 R /Resources << /Font << /F1 $fontId 0 R >> >> >>")
        add("<< /Length ${stream.length} >>\nstream\n$stream\nendstream")
    }
    val kids = pageIds.joinToString(" ") { "$it 0 R" }
    objects[0] = "<< /Type /Catalog /Pages 2 0 R >>".toByteArray()
    objects[1] = "<< /Type /Pages /Count ${streams.size} /Kids [$kids] >>".toByteArray()
    val out = StringBuilder("%PDF-1.4\n")
    val offsets = IntArray(objects.size)
    objects.forEachIndexed { index, body ->
        offsets[index] = out.length
        out.append("${index + 1} 0 obj\n")
        out.append(body.toString(Charsets.US_ASCII))
        out.append("\nendobj\n")
    }
    val xref = out.length
    out.append("xref\n0 ${objects.size + 1}\n")
    out.append("0000000000 65535 f \n")
    offsets.forEach { offset ->
        out.append("%010d 00000 n \n".format(offset))
    }
    out.append("trailer << /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    return out.toString().toByteArray(Charsets.US_ASCII)
}
