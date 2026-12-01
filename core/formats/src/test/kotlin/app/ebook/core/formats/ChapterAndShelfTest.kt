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
        repeat(200) { ReadingLibrary(root).books() }
        val cold = System.nanoTime() - coldStart
        println("BENCH library-index warmNs=$warm coldNs=$cold")
        assertTrue(warm < cold, "warm $warm cold $cold")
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
