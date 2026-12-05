// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NarrationBufferTest {
    @Test fun oneHugeItemIsSpokenInBoundedPieces() {
        val body = "word ".repeat(2_500)
        val segments = body.chunked(100).map { "chap.xhtml" to it }
        val chapters = chunkNarration(segments, maxChars = 1_000)
        assertTrue(chapters.size > 1)
        assertTrue(chapters.all { it.text.length <= 1_000 })
        assertEquals(body, chapters.joinToString("") { it.text })
        assertTrue(chapters.all { it.id == "chap.xhtml" })
    }

    @Test fun aNewHrefClosesTheOpenPiece() {
        val chapters = chunkNarration(
            listOf("a.xhtml" to "aaa", "b.xhtml" to "bbb"),
            maxChars = 80_000,
        )
        assertEquals(listOf("a.xhtml", "b.xhtml"), chapters.map { it.id })
        assertEquals(listOf("aaa", "bbb"), chapters.map { it.text })
    }
}
