// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class RenderingTextTest {
    @Test fun aBareBreakDoesNotEndTheHtmlChapter() {
        val html = "<p>Hello<br>there</p><p>After the break.</p>"
        val chapters = chaptersFromHtml("Gutenberg", html)
        val text = chapters.joinToString("\n") { it.text }
        val xhtml = chapters.joinToString("\n") { it.xhtml }
        assertTrue(text.contains("Hello"))
        assertTrue(text.contains("there"))
        assertTrue(text.contains("After the break"))
        assertFalse(xhtml.contains("<br>"))
        assertTrue(xhtml.contains("there"))
        assertTrue(xhtml.contains("After the break"))
    }

    @Test fun markdownTablesAreCells() {
        val (html, plain) = markdownToHtml("| A | B |\n| --- | --- |\n| one | two |")
        assertTrue(html.contains("<td>"))
        assertTrue(html.contains("one"))
        assertFalse(plain.contains("|"))
        assertTrue(plain.contains("one"))
        assertTrue(plain.contains("two"))
    }

    @Test fun wrappedLinesJoinAndBlankLinesStay() {
        val joined = reflowWrappedLines("Alice was\nbeginning to\n\nget very\ntired")
        assertEquals("Alice was beginning to\n\nget very tired", joined)
    }

    @Test fun xpsKeepsTheHeadingApartAndDropsALineBreakHyphen() {
        val xml = """
            <FixedPage>
              <Glyphs UnicodeString="The heading" OriginX="20" OriginY="120" />
              <Glyphs UnicodeString="daisy-" OriginX="20" OriginY="80" />
              <Glyphs UnicodeString="chain of events" OriginX="70" OriginY="80" />
              <Glyphs UnicodeString="continues here." OriginX="20" OriginY="64" />
              <Glyphs UnicodeString="The next paragraph." OriginX="20" OriginY="20" />
            </FixedPage>
        """.trimIndent()
        val text = XpsText.assemble(XpsText.glyphs(xml))
        assertTrue(text.startsWith("The heading\n\n"), text)
        assertTrue(text.contains("daisy-chain of events"), text)
        assertFalse(text.contains("daisychain"), text)
        assertTrue(text.contains("daisy-chain of events continues here."), text)
        assertTrue(text.contains("\n\nThe next paragraph."), text)
    }

    @Test fun anOldImportKeepsItsPlaceAndLosesTheTempTitle(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) {
        val library = ReadingLibrary(root.toFile())
        val chapter = EpubChapter(
            "Night Market",
            xhtmlDocument("Night Market", "<p>Hello there.</p>"),
            "Hello there.",
        )
        val imported = document(app.ebook.core.model.BookFormat.HTML, "Night Market", emptyList(), "Hello there.", listOf(chapter))
        val book = library.add("content://books/night", imported, "night", 5L)
        val parked = """{"href":"spine/0.xhtml","type":"application/xhtml+xml","locations":{"progression":0.4,"charOffset":"120"}}"""
        library.rememberPlace(book.id, parked)
        val xhtml = java.io.File(book.readingCopyPath!!, "publication").walkTopDown()
            .first { it.isFile && it.readText().contains("Hello") }
        xhtml.writeText(xhtml.readText().replace("<br/>", "<br>").replace("<p>", "<p>Hello<br>"))
        java.io.File(book.readingCopyPath!!, LibraryMigration.MARKER).delete()
        val stale = book.copy(title = "import-123e4567-e89b-12d3-a456-426614174000")
        val loaded = library.load(stale)!!
        assertEquals("Night Market", loaded.title)
        assertEquals("Night Market", library.books().single().title)
        assertEquals(parked, library.books().single().lastLocator?.json)
        assertFalse(LibraryMigration.needsMarkupRepair(xhtml.readText()))
        assertTrue(xhtml.readText().contains("Hello"))
        assertTrue(java.io.File(book.readingCopyPath!!, "speakable.txt").readText().contains("Hello"))
    }

    @Test fun aMismatchedBodyIsRewrittenAndAGenericTitleLosesToTheFileName() {
        val broken = "<html><body><p>Hello<br>there<body>tail"
        val repaired = LibraryMigration.repairMarkup(broken)
        assertFalse(LibraryMigration.needsMarkupRepair(repaired))
        assertTrue(repaired.contains("there"))
        assertEquals(
            "Alice",
            LibraryMigration.chooseTitle(
                "import-123e4567-e89b-12d3-a456-426614174000",
                listOf("book", LibraryMigration.titleFromSource("content://docs/document/primary:Download/Alice.epub")),
            ),
        )
    }

    @Test fun anImportTempNameIsNotTheTitle() {
        val temp = File("import-123e4567-e89b-12d3-a456-426614174000.bin")
        assertEquals("Wonderland", bookTitle("Wonderland.xps", temp, null))
        assertEquals("Night Market", bookTitle(null, temp, "Night Market"))
        assertEquals("Book", bookTitle(null, temp, null))
        val named = File("import-123e4567-e89b-12d3-a456-426614174000-Alice.cbz")
        assertEquals("Alice", bookTitle(null, named, null))
    }
}
