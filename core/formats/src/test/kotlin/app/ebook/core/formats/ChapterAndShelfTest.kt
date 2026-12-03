// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import app.ebook.core.model.Locator
import app.ebook.core.model.ReadingLocator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ChapterAndShelfTest {
    @TempDir lateinit var tmp: File

    @Test fun wordLinksUsePlainOffsetsAndDoNotKeepScripts() {
        val html = "<p>Hello <b>world</b>.</p><script>alert(1)</script>"
        val linked = ChapterDocuments.withWordLinks(html)
        assertFalse(linked.contains("<script"))
        assertTrue(linked.contains("ebook://word/0"))
        assertTrue(linked.contains("ebook://word/6"))
        val marked = ChapterDocuments.mark(linked, wordStart = 6, sentenceStarts = setOf(0, 6))
        assertTrue(marked.contains("class=\"ebook-word mark sent\""))
        assertTrue(marked.contains("class=\"ebook-word sent\""))
    }

    @Test fun headTitleAndStyleAreNotSpokenOrLinked() {
        val html = "<html><head><title>Chapter One</title><style>p{margin:0} .x{color:red}</style></head><body><p>Hello world.</p></body></html>"
        val plain = ChapterDocuments.parse(html).plain
        assertFalse(plain.contains("Chapter One"))
        assertFalse(plain.contains("margin"))
        assertTrue(plain.contains("Hello world."))
        val linked = ChapterDocuments.withWordLinks(html)
        val head = linked.substringBefore("<body>")
        assertFalse(head.contains("ebook://word/"))
        assertFalse(linked.substringAfter("<style>").substringBefore("</style>").contains("ebook-word"))
        assertEquals(plain, ChapterDocuments.parse(linked).plain)
    }

    @Test fun aBookLocatorSurvivesAReload() {
        val root = File(tmp, "places")
        val library = ReadingLibrary(root)
        library.add("content://books/placed", doc(1), "placed", 1L)
        val json = Locator.fixed(pageIndex = 4, inPageOffset = 18, mediaType = "application/pdf").json()
        library.rememberPlace("placed", json)
        val again = ReadingLibrary(root)
        assertEquals(ReadingLocator(json), again.books().single().lastLocator)
        assertEquals(json, Locator.parse(again.books().single().lastLocator!!.json)!!.json())
    }

    @Test fun shelfSeesABookAddedByAnotherLibraryInstance() {
        val root = File(tmp, "shared")
        val shelf = ReadingLibrary(root)
        assertTrue(shelf.books().isEmpty())
        val importer = ReadingLibrary(root)
        importer.add("content://books/added", doc(1), "added", 1L)
        val visible = shelf.books()
        assertEquals(listOf("Book 1"), visible.map { it.title })
        assertTrue(File(root, "library.json").isFile)
    }

    @Test fun deleteStaysInsideTheLibraryAndDropsTheIndex() {
        val root = File(tmp, "shelf")
        val library = ReadingLibrary(root)
        val outside = File(tmp, "original.epub")
        outside.writeText("keep me")
        val book = library.add(
            sourceUri = "content://books/1",
            document = ImportedDocument(
                format = BookFormat.TXT,
                title = "Note",
                authors = emptyList(),
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = "Hello.",
                epubBytes = null,
            ),
            id = "1",
            addedAtEpochMs = 1L,
        )
        val escaped = book.copy(readingCopyPath = outside.absolutePath)
        library.remove(escaped)
        assertTrue(outside.exists())
        assertTrue(library.books().isEmpty())
        assertTrue(SafImportPolicy.releaseStoredGrant("content://books/1"))
        assertFalse(SafImportPolicy.releaseStoredGrant("/storage/emulated/0/book.epub"))
    }

    @Test fun indexCacheIsFasterThanRereadingTheFile() {
        val root = File(tmp, "bench")
        val library = ReadingLibrary(root)
        repeat(40) { index ->
            library.add("content://b/$index", doc(index), "id-$index", index.toLong())
        }
        library.books()
        val warmStart = System.nanoTime()
        repeat(200) { library.books() }
        val warm = System.nanoTime() - warmStart
        val coldStart = System.nanoTime()
        repeat(200) { library.readIndexFile() }
        val cold = System.nanoTime() - coldStart
        println("BENCH library-index warmNs=$warm coldNs=$cold")
        assertTrue(warm < cold, "warm $warm cold $cold")
    }

    @Test fun chapterPrepCacheSkipsASecondScan() {
        val dir = File(tmp, "prep")
        dir.mkdirs()
        val html = "<head><title>T</title><style>p{margin:0}</style></head><p>" + "word ".repeat(4000) + "</p>"
        val coldStart = System.nanoTime()
        val first = ChapterPrep.prepare(html, dir, dir)
        val cold = System.nanoTime() - coldStart
        val warmStart = System.nanoTime()
        val second = ChapterPrep.prepare(html, dir, dir)
        val warm = System.nanoTime() - warmStart
        println("BENCH chapter-prep coldNs=$cold warmNs=$warm")
        assertTrue(warm < cold, "warm $warm cold $cold")
        assertEquals(first.plain, second.plain)
        assertFalse(first.plain.contains("margin"))
        assertTrue(first.plain.contains("word"))
    }

    @Test fun inlinerCacheSkipsRepeatReads() {
        val dir = File(tmp, "chap")
        dir.mkdirs()
        val image = File(dir, "pic.jpg")
        image.writeBytes(ByteArray(256 * 1024) { 7 })
        val html = "<img src=\"pic.jpg\">"
        val coldStart = System.nanoTime()
        repeat(12) { HtmlInliner.inlineUncached(html, dir, dir) }
        val cold = System.nanoTime() - coldStart
        val warmStart = System.nanoTime()
        repeat(12) { HtmlInliner.inline(html, dir, dir) }
        val warm = System.nanoTime() - warmStart
        println("BENCH html-inline uncachedNs=$cold cachedNs=$warm")
        assertTrue(warm < cold, "cached $warm uncached $cold")
        val transparent = HtmlInliner.inline(html, dir, dir, transparentPage = true, textColorHex = "#112233")
        assertTrue(transparent.contains("background:transparent"))
        assertTrue(transparent.contains("color:#112233"))
    }

    private fun doc(index: Int) = ImportedDocument(
        format = BookFormat.TXT,
        title = "Book $index",
        authors = listOf("A"),
        fixedLayout = false,
        mode = ReadMode.REFLOW,
        speakableText = "Sentence $index.",
        epubBytes = null,
    )
}
