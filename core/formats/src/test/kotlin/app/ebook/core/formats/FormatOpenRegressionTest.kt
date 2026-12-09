// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * Generated CC0 fixtures only. Nothing here is a copyrighted book.
 * DjVu has no decoder on the JVM, so the test installs the same page-count hook the device uses.
 */
class FormatOpenRegressionTest {
    @TempDir
    lateinit var temp: Path

    @Test fun everySupportedFormatOpensAndPdfPagesLoad() {
        // WHY: a format the importer accepts has to open. A crash, or a PDF whose pages never load, is a standing failure.
        val previous = KindleCodecs.djvuPageCount
        KindleCodecs.djvuPageCount = { 2 }
        try {
            val opened = linkedMapOf<BookFormat, ImportResult.Ok>()
            fun open(name: String, bytes: ByteArray) {
                val result = EbookImporter.read(file(name, bytes), name)
                assertTrue(result is ImportResult.Ok, "$name opened as $result")
                val ok = result as ImportResult.Ok
                opened[ok.document.format] = ok
            }
            open("story.epub", epubWithChapter("Hello from the spine."))
            val pdf = twoPageTextPdf()
            open("pages.pdf", pdf)
            open("comic.cbz", zipBytes(listOf("2.png" to pngBytes(), "10.png" to pngBytes())))
            open("comic.cbr", storedRar("page.png", pngBytes()))
            open("notes.fb2", fictionBook().toByteArray())
            open("packed.fb2.zip", zipBytes(listOf("book.fb2" to fictionBook().toByteArray())))
            open("hello.mobi", mobiBytes("Harbor", "<p>Hello Kindle.</p>".toByteArray()))
            open("book.azw3", mobiBytes("KF8", "<p>Hello KF8.</p>".toByteArray(), mobiType = 248))
            open("plain.txt", "Line one.\n\nLine two.".toByteArray())
            open("page.html", "<html><body><p>Hello page.</p></body></html>".toByteArray())
            open("notes.md", "# Notes\n\nA paragraph.\n".toByteArray())
            open("note.rtf", "{\\rtf1\\ansi Hello world.}".toByteArray())
            open(
                "memo.docx",
                zipBytes(listOf("word/document.xml" to "<document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>Hello office.</w:t></w:r></w:p></w:body></document>".toByteArray())),
            )
            val djvu = ByteArray(16)
            "AT&TFORM".toByteArray().copyInto(djvu)
            "DJVU".toByteArray().copyInto(djvu, 12)
            open("scan.djvu", djvu)
            open(
                "book.xps",
                zipBytes(listOf("Documents/1/Pages/1.fpage" to "<FixedPage><Glyphs UnicodeString=\"Hello xps page.\"/></FixedPage>".toByteArray())),
            )
            open("scan.png", pngBytes())
            assertEquals(BookFormat.entries.toSet(), opened.keys)
            opened.values.forEach { ok ->
                assertTrue(ok.document.title.isNotBlank() || ok.document.format == BookFormat.DJVU || ok.document.format == BookFormat.SCANNED_IMAGES)
            }
            val sketch = PdfSketch.read(file("pages.pdf", pdf))
            assertEquals(2, sketch.pageCount)
            assertTrue(sketch.text.contains("Page one hello"))
            assertTrue(sketch.text.contains("Page two hello"))
            val first = checkNotNull(PdfContentText.layout(pdf, 0)) { "PDF page 0 did not load" }
            val second = checkNotNull(PdfContentText.layout(pdf, 1)) { "PDF page 1 did not load" }
            assertTrue(first.layout.text.contains("Page one hello"))
            assertTrue(second.layout.text.contains("Page two hello"))
            assertTrue(first.layout.words.isNotEmpty())
            assertTrue(second.layout.words.isNotEmpty())
            assertEquals(null, PdfContentText.layout(pdf, 2))
        } finally {
            KindleCodecs.djvuPageCount = previous
        }
    }

    private fun fictionBook(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
          <description><title-info>
            <author><first-name>Ada</first-name><last-name>Lovelace</last-name></author>
            <book-title>Notes</book-title>
          </title-info></description>
          <body><section><p>Hello fiction.</p></section></body>
        </FictionBook>
    """.trimIndent()

    private fun file(name: String, bytes: ByteArray): File = File(temp.toFile(), name).apply { writeBytes(bytes) }
}

/** Two uncompressed pages. The text is original and short enough to commit as a generator, not a book. */
internal fun twoPageTextPdf(): ByteArray {
    val stream1 = "BT /F1 12 Tf 72 100 Td (Page one hello.) Tj ET\n"
    val stream2 = "BT /F1 12 Tf 72 100 Td (Page two hello.) Tj ET\n"
    return pdfDocument(listOf(stream1, stream2))
}

internal fun pdfDocument(streams: List<String>): ByteArray {
    val objects = ArrayList<String>()
    objects += "<< /Type /Catalog /Pages 2 0 R >>"
    val kids = streams.indices.joinToString(" ") { "${it + 3} 0 R" }
    objects += "<< /Type /Pages /Count ${streams.size} /Kids [$kids] >>"
    streams.forEachIndexed { index, _ ->
        val contents = 3 + streams.size + index
        objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Contents $contents 0 R >>"
    }
    streams.forEach { stream ->
        objects += "<< /Length ${stream.length} >>\nstream\n${stream}endstream"
    }
    val body = StringBuilder("%PDF-1.4\n")
    objects.forEachIndexed { index, obj ->
        body.append("${index + 1} 0 obj\n").append(obj).append("\nendobj\n")
    }
    body.append("trailer << /Root 1 0 R >>\n%%EOF\n")
    return body.toString().toByteArray(Charsets.ISO_8859_1)
}
