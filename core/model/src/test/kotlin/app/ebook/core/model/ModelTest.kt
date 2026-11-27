// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ModelTest {
    @Test fun mimeTypeLookupIgnoresCaseAndParameters() {
        assertEquals(BookFormat.EPUB, BookFormat.fromMimeType("Application/EPUB+zip"))
        assertEquals(BookFormat.TXT, BookFormat.fromMimeType("text/plain; charset=utf-8"))
        assertNull(BookFormat.fromMimeType("application/octet-stream"))
        assertNull(BookFormat.fromMimeType(null))
    }

    @Test fun textRangeIsHalfOpen() {
        val r = TextRange(2, 5)
        assertEquals(3, r.length)
        assertTrue(2 in r)
        assertTrue(4 in r)
        assertFalse(5 in r)
    }

    @Test fun textRangeRejectsInvalidBounds() {
        assertThrows<IllegalArgumentException> { TextRange(-1, 2) }
        assertThrows<IllegalArgumentException> { TextRange(5, 4) }
    }
}
