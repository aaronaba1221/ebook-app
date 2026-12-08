// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import app.ebook.core.model.readsAsText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class ChapterSplitTest {
    @TempDir
    lateinit var temp: Path

    @Test fun aLargeTextFileIsSplitIntoBoundedSections() {
        val body = buildString {
            append("START-A\n\n")
            append("alpha ".repeat(20_000))
            append("\n\nSTART-B\n\n")
            append("beta ".repeat(20_000))
        }
        assertTrue(body.length > ChapterSplit.MAX_CHARS)
        val imported = EbookImporter.read(file("big.txt", body), "big.txt") as ImportResult.Ok
        val saved = ReadingLibrary(File(temp.toFile(), "lib")).let { library ->
            val book = library.add("content://books/big", imported.document, "big", 1L)
            library.load(book)!!
        }
        assertTrue(saved.chapters.size > 1, "chapters=${saved.chapters.size}")
        assertTrue(saved.chapters.all { it.html.length <= 240_000 })
        assertTrue(saved.chapters.first().html.contains("START-A"))
        assertTrue(saved.chapters.any { it.html.contains("START-B") })
        assertTrue(saved.chapters.none { it.html.contains("START-A") && it.html.contains("START-B") })
    }

    @Test fun oneOversizedSpineItemIsSplitWithoutLoadingItWhole() {
        val paragraph = "sentence ".repeat(40_000)
        assertTrue(paragraph.length > ChapterSplit.MAX_CHARS)
        val epub = epubWithChapter(paragraph)
        val imported = EbookImporter.read(file("huge.epub", epub), "huge.epub") as ImportResult.Ok
        val loaded = ReadingLibrary(File(temp.toFile(), "huge")).let { library ->
            library.load(library.add("content://books/huge", imported.document, "huge", 3L))!!
        }
        assertTrue(loaded.chapters.size > 1, "chapters=${loaded.chapters.size}")
        assertTrue(loaded.chapters.all { htmlToText(it.html).length <= ChapterSplit.MAX_CHARS + 2_000 })
    }

    @Test fun htmlAndEpubHeadingsStaySeparateSections() {
        val html = "<html><head><title>Notes</title></head><body>" +
            "<h1>Chapter 1</h1><p>${"one ".repeat(5_000)}</p>" +
            "<h1>Chapter 2</h1><p>${"two ".repeat(5_000)}</p></body></html>"
        val htmlBook = EbookImporter.read(file("notes.html", html), "notes.html") as ImportResult.Ok
        assertTrue(htmlBook.document.speakableText.contains("Chapter 1"))
        assertTrue(htmlBook.document.speakableText.contains("Chapter 2"))
        val epub = epubWithChapter(
            "Chapter 1\n\n" + "one ".repeat(30_000) + "\n\nChapter 2\n\n" + "two ".repeat(30_000),
        )
        val epubBook = EbookImporter.read(file("long.epub", epub), "long.epub") as ImportResult.Ok
        assertEquals(BookFormat.EPUB, epubBook.document.format)
        val loaded = ReadingLibrary(File(temp.toFile(), "epub")).let { library ->
            library.load(library.add("content://books/epub", epubBook.document, "epub", 2L))!!
        }
        assertTrue(loaded.chapters.size > 1)
        assertTrue(loaded.chapters.all { htmlToText(it.html).length <= ChapterSplit.MAX_CHARS + 2_000 })
    }

    @Test fun textFormatsCacheASplitEpubSpine() {
        val long = "Chapter 1\n\n" + "alpha ".repeat(20_000) + "\n\nChapter 2\n\n" + "beta ".repeat(20_000)
        val samples = listOf(
            "a.txt" to long,
            "a.md" to "# Chapter 1\n\n" + "alpha ".repeat(20_000) + "\n\n# Chapter 2\n\n" + "beta ".repeat(20_000),
            "a.html" to "<h1>Chapter 1</h1><p>${"alpha ".repeat(20_000)}</p><h1>Chapter 2</h1><p>${"beta ".repeat(20_000)}</p>",
            "a.rtf" to "{\\rtf1 $long}",
        )
        for ((name, body) in samples) {
            val result = EbookImporter.read(file(name, body), name) as ImportResult.Ok
            val bytes = result.document.epubBytes ?: error(name)
            assertTrue(bytes.isNotEmpty(), name)
            val names = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.map { it.name }.toList()
            }
            val chapters = names.filter { it.startsWith("OEBPS/chap-") && it.endsWith(".xhtml") }
            assertTrue(chapters.size > 1, "$name spine=$chapters")
        }
        assertTrue(BookFormat.TXT.readsAsText())
        assertTrue(BookFormat.MOBI.readsAsText())
        assertTrue(BookFormat.AZW3.readsAsText())
        assertTrue(BookFormat.FB2.readsAsText())
        assertTrue(BookFormat.DOCX.readsAsText())
        assertTrue(BookFormat.XPS.readsAsText())
        assertFalse(BookFormat.PDF.readsAsText())
        assertFalse(BookFormat.CBZ.readsAsText())
    }

    @Test fun eachTextAndImageFormatOpensAFirstPage() {
        val txt = EbookImporter.read(file("a.txt", "Hello plain."), "a.txt") as ImportResult.Ok
        val html = EbookImporter.read(file("a.html", "<html><body><p>Hello html.</p></body></html>"), "a.html") as ImportResult.Ok
        val rtf = EbookImporter.read(file("a.rtf", "{\\rtf1 Hello rtf.}"), "a.rtf") as ImportResult.Ok
        val md = EbookImporter.read(file("a.md", "# Title\n\nHello markdown."), "a.md") as ImportResult.Ok
        val fb2 = """
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description><title-info><book-title>Fb</book-title></title-info></description>
              <body><section><title><p>One</p></title><p>Hello fiction.</p></section></body>
            </FictionBook>
        """.trimIndent()
        val fiction = EbookImporter.read(file("a.fb2", fb2), "a.fb2") as ImportResult.Ok
        val docx = zipBytes(
            listOf(
                "word/document.xml" to "<document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>Hello office.</w:t></w:r></w:p></w:body></document>".toByteArray(),
            ),
        )
        val office = EbookImporter.read(file("a.docx", docx), "a.docx") as ImportResult.Ok
        val comic = zipBytes(listOf("1.png" to pngBytes()))
        val cbz = EbookImporter.read(file("a.cbz", comic), "a.cbz") as ImportResult.Ok
        val epub = EbookImporter.read(file("a.epub", epubWithChapter("Hello epub.")), "a.epub") as ImportResult.Ok
        val library = ReadingLibrary(File(temp.toFile(), "all"))
        listOf(txt, html, rtf, md, fiction, office, epub).forEachIndexed { index, result ->
            val loaded = library.load(library.add("content://b/$index", result.document, "id-$index", index.toLong()))!!
            assertTrue(loaded.chapters.isNotEmpty(), result.document.format.name)
            assertTrue(htmlToText(loaded.chapters.first().html).isNotBlank(), result.document.format.name)
        }
        val pages = library.load(library.add("content://b/cbz", cbz.document, "cbz", 9L))!!
        assertEquals(1, pages.pageCount)
        assertEquals(ReadMode.PAGES, pages.mode)
    }

    @Test fun headingLessHtmlKeepsItsTags() {
        val html = "<p><em>AAA</em>${"a".repeat(50_000)}</p><p><em>BBB</em>${"b".repeat(50_000)}</p>"
        val slices = ChapterSplit.splitMarkup("Doc", html)
        assertTrue(slices.size > 1)
        assertTrue(slices.first().html.contains("<em>AAA</em>"))
        assertFalse(slices.first().html.contains("BBB"))
        assertTrue(slices.last().html.contains("<em>BBB</em>"))
    }

    @Test fun textAndHtmlImportStreamTheFile() {
        val source = File("src/main/kotlin/app/ebook/core/formats/Import.kt").readText()
        val text = source.substringAfter("private fun readStreamedText").substringBefore("private fun readHtml")
        val html = source.substringAfter("private fun readHtml").substringBefore("private fun ")
        assertFalse(text.contains("readBytes()"))
        assertFalse(html.contains("readBytes()"))
    }

    @Test fun aTextFileIsSplitWithoutOneByteArray() {
        val file = file("novel.txt", "Chapter 1\n" + "word ".repeat(20_000) + "\nChapter 2\n" + "line ".repeat(20_000))
        val sections = ChapterSplit.readPlain(file, "Novel")
        assertTrue(sections.size >= 2)
        assertTrue(sections.all { it.text.length <= 80_000 })
        assertTrue(sections.any { it.title.contains("Chapter 1") })
    }

    private fun file(name: String, text: String) = file(name, text.toByteArray())

    private fun file(name: String, bytes: ByteArray): File =
        File(temp.toFile(), name).apply { parentFile?.mkdirs(); writeBytes(bytes) }
}
