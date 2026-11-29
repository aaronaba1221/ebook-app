// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.library

import app.ebook.core.model.Book
import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryContentTest {

    @Test fun emptyLibraryIsTextOnlyAndHidesTheArtHeader() {
        val content = LibraryContent(emptyList())
        assertTrue(content.isEmpty)
        assertFalse(content.showArtHeader)
        assertTrue(content.books.isEmpty())
    }

    @Test fun populatedLibraryShowsTheArtHeaderAndKeepsShelfOrder() {
        val books = listOf(book("a", "Alpha"), book("b", "Beta"))
        val content = LibraryContent(books)
        assertFalse(content.isEmpty)
        assertTrue(content.showArtHeader)
        assertEquals(listOf("Alpha", "Beta"), content.books.map { it.title })
    }

    private fun book(id: String, title: String) = Book(
        id = id,
        title = title,
        authors = listOf("Author"),
        format = BookFormat.EPUB,
        sourceUri = "content://books/$id",
        addedAtEpochMs = 0L,
    )
}
