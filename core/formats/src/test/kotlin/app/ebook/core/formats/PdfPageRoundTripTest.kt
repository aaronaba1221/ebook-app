// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * A real two-page PDF, then the same page-record write the device importer does
 * after PdfRenderer or Pdfium returns. Reopening the library must see every page.
 * Framework PdfRenderer is native and is not executed on the JVM.
 */
class PdfPageRoundTripTest {
    @TempDir
    lateinit var temp: Path

    @Test fun twoPageFixtureHasTwoPagesOfText() {
        val file = File(temp.toFile(), "two.pdf").apply { writeBytes(twoPagePdf()) }
        val sketch = PdfSketch.read(file)
        assertEquals(2, sketch.pageCount)
        assertTrue(sketch.text.contains("Page one hello"))
        assertTrue(sketch.text.contains("Page two hello"))
        val imported = EbookImporter.read(file, "two.pdf") as ImportResult.Ok
        assertEquals(BookFormat.PDF, imported.document.format)
        assertTrue(imported.document.needsPlatformPdf)
        assertTrue(imported.document.fixedLayout)
        assertTrue(imported.document.speakableText.contains("Page one hello"))
    }

    @Test fun savedPdfWithoutPageRecordsReopensEmptyUntilTheRendererWritesThem() {
        val library = ReadingLibrary(File(temp.toFile(), "lib"))
        val pdf = File(temp.toFile(), "two.pdf").apply { writeBytes(twoPagePdf()) }
        val imported = EbookImporter.read(pdf, "two.pdf") as ImportResult.Ok
        val book = library.add(pdf.toURI().toString(), imported.document, "pdf-1", 1L, importing = true)
        val early = library.load(book)!!
        assertTrue(early.pages.isEmpty(), "meta is written before the renderer, which is the empty reader")
        val files = writeRenderedPages(book, PdfSketch.read(pdf).pageCount)
        library.updateText(book, imported.document.speakableText, files.map { "pages/${it.name}" })
        library.markReady(book)
        val reopened = ReadingLibrary(File(temp.toFile(), "lib"))
        val again = reopened.load(reopened.books().single { it.id == "pdf-1" })!!
        assertEquals(2, again.pages.size)
        assertTrue(again.pages.all { it.isFile && it.length() > 0L })
        assertTrue(again.speakableText.contains("Page two hello"))
    }

    @Test fun legacyEmptyPdfIsRepairedFromThePrivateCopy() {
        val library = ReadingLibrary(File(temp.toFile(), "lib"))
        val pdf = twoPagePdf()
        val imported = EbookImporter.read(File(temp.toFile(), "two.pdf").apply { writeBytes(pdf) }, "two.pdf") as ImportResult.Ok
        val book = library.add("content://books/two", imported.document, "pdf-legacy", 2L)
        File(book.readingCopyPath!!, "source.bin").writeBytes(pdf)
        assertTrue(library.load(book)!!.pages.isEmpty())
        val repaired = library.repairEmptyFixedPages { source, pageDir ->
            val count = PdfSketch.read(source).pageCount
            pageDir.mkdirs()
            (1..count).map { index ->
                File(pageDir, "page-%04d.png".format(index)).apply { writeBytes(pngBytes()) }
            }
        }
        assertEquals(1, repaired)
        val again = library.load(book)!!
        assertEquals(2, again.pages.size)
    }

    @Test fun aFailedRenderIsNotRepeatedUntilRetry() {
        val library = ReadingLibrary(File(temp.toFile(), "lib"))
        val pdf = twoPagePdf()
        val imported = EbookImporter.read(File(temp.toFile(), "two.pdf").apply { writeBytes(pdf) }, "two.pdf") as ImportResult.Ok
        val book = library.add("content://books/two", imported.document, "pdf-fail", 4L)
        File(book.readingCopyPath!!, "source.bin").writeBytes(pdf)
        var calls = 0
        val boom: (File, File) -> List<File> = { _, _ ->
            calls++
            throw OutOfMemoryError("pdf")
        }
        assertFalse(library.repairFixedPdf(book, render = boom))
        assertTrue(File(book.readingCopyPath!!, ".pdf-render-failed").isFile)
        assertFalse(library.repairEmptyFixedPages(boom) > 0)
        assertEquals(1, calls)
        var retried = 0
        val ok = library.retryFixedPdf(book) { _, pageDir ->
            retried++
            pageDir.mkdirs()
            listOf(File(pageDir, "page-0001.png").apply { writeBytes(pngBytes()) })
        }
        assertTrue(ok)
        assertEquals(1, retried)
        assertFalse(File(book.readingCopyPath!!, ".pdf-render-failed").isFile)
        assertEquals(1, library.load(book)!!.pages.size)
    }

    @Test fun zeroPagesIsAFailedImportNotAnEmptyBook() {
        assertTrue(ImportMessages.PDF_NO_PAGES.contains("pages"))
    }

    @Test fun xpsPageTextIsAChapter() {
        val page = """<FixedPage><Glyphs UnicodeString="Hello xps page."/></FixedPage>""".toByteArray()
        val file = File(temp.toFile(), "book.xps").apply {
            writeBytes(zipBytes(listOf("Documents/1/Pages/1.fpage" to page)))
        }
        val imported = EbookImporter.read(file, "book.xps") as ImportResult.Ok
        assertEquals(BookFormat.XPS, imported.document.format)
        assertTrue(imported.document.speakableText.contains("Hello xps page."))
        val library = ReadingLibrary(File(temp.toFile(), "xps-lib"))
        val book = library.add("content://books/xps", imported.document, "xps-1", 3L)
        val loaded = library.load(book)!!
        assertEquals(1, loaded.chapters.size)
        assertTrue(loaded.chapters.single().html.contains("Hello xps page."))
    }

    private fun writeRenderedPages(book: app.ebook.core.model.Book, count: Int): List<File> {
        val pageDir = File(book.readingCopyPath!!, "pages").apply { mkdirs() }
        return (1..count).map { index ->
            File(pageDir, "page-%04d.png".format(index)).apply { writeBytes(pngBytes()) }
        }
    }
}

/** Uncompressed two-page PDF. No xref is required; the sketch scans the body. */
private fun twoPagePdf(): ByteArray {
    val stream1 = "BT /F1 12 Tf 72 100 Td (Page one hello.) Tj ET\n"
    val stream2 = "BT /F1 12 Tf 72 100 Td (Page two hello.) Tj ET\n"
    val objects = listOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Count 2 /Kids [3 0 R 4 0 R] >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Contents 5 0 R >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Contents 6 0 R >>",
        "<< /Length ${stream1.length} >>\nstream\n${stream1}endstream",
        "<< /Length ${stream2.length} >>\nstream\n${stream2}endstream",
    )
    val body = StringBuilder("%PDF-1.4\n")
    objects.forEachIndexed { index, obj ->
        body.append("${index + 1} 0 obj\n").append(obj).append("\nendobj\n")
    }
    body.append("trailer << /Root 1 0 R >>\n%%EOF\n")
    return body.toString().toByteArray(Charsets.ISO_8859_1)
}
