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

    @Test fun anImportTempNameIsNotTheTitle() {
        val temp = File("import-123e4567-e89b-12d3-a456-426614174000.bin")
        assertEquals("Wonderland", bookTitle("Wonderland.xps", temp, null))
        assertEquals("Night Market", bookTitle(null, temp, "Night Market"))
        assertEquals("Book", bookTitle(null, temp, null))
        val named = File("import-123e4567-e89b-12d3-a456-426614174000-Alice.cbz")
        assertEquals("Alice", bookTitle(null, named, null))
    }
}
