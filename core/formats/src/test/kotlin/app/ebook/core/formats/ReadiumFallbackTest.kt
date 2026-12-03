// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ReadiumFallbackTest {
    @TempDir lateinit var tmp: Path

    @Test fun aFailedOpenIsRememberedOnTheBook() {
        val library = ReadingLibrary(tmp.resolve("lib").toFile())
        val book = library.add(
            sourceUri = "content://books/1",
            document = ImportedDocument(
                format = BookFormat.EPUB,
                title = "Fallback",
                authors = emptyList(),
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = "Hello.",
                epubBytes = null,
            ),
            id = "book-1",
            addedAtEpochMs = 1L,
        )
        assertFalse(library.readiumFailed(book))
        library.markReadiumFailed(book)
        assertTrue(library.readiumFailed(book))
        val again = ReadingLibrary(tmp.resolve("lib").toFile()).books().single()
        assertTrue(library.readiumFailed(again))
        library.clearReadiumFailed(again)
        assertFalse(library.readiumFailed(again))
    }
}
