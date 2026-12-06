// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PdfNarrationRegressionTest {
    @Test fun autoTurnWaitsForTheLastEighthOfThePage() {
        // WHY: a fixed regression. Narration may turn a PDF page only from the last eighth, not from the middle of the page.
        val length = 800
        val tail = length / 8
        assertEquals(100, tail)
        assertFalse(PdfPageSpeech.reachedEnd(0, length))
        assertFalse(PdfPageSpeech.reachedEnd(length - tail - 1, length))
        assertTrue(PdfPageSpeech.reachedEnd(length - tail, length))
        assertTrue(PdfPageSpeech.reachedEnd(length - 1, length))
        assertFalse(PdfPageSpeech.reachedEnd(-1, length))
        assertFalse(PdfPageSpeech.reachedEnd(0, 1))
        assertFalse(PdfPageSpeech.reachedEnd(0, 0))
        // A short page still uses a tail of at least 64 characters, so a one-word page does not turn on the first glyph.
        assertFalse(PdfPageSpeech.reachedEnd(10, 80))
        assertTrue(PdfPageSpeech.reachedEnd(80 - 64, 80))
    }

    @Test fun sentenceBoxesFollowCharacterOffsetsNotWordOrLineIndexes() {
        // WHY: a fixed regression. The PDF sentence is the characters it contains. A word index or a line index is a different number.
        val raw = "Hel-\nlo world. Next stays."
        val indexed = EmbeddedTextIndex.clean(raw)
        assertEquals(indexed.text.length, indexed.rawIndex.size)
        val next = indexed.text.indexOf("Next")
        assertTrue(next > 0)
        assertEquals('N', raw[indexed.rawIndex[next]])
        assertEquals('N', indexed.text[next])
        val boxes = List(indexed.text.length) { at ->
            if (indexed.text[at].isWhitespace()) null else PageSpan(0, 0, 0.1f, 0.1f, 0.2f, 0.2f)
        }
        val layout = PageLayout.fromCharBoxes(indexed.text, boxes)
        val word = layout.words.first { next in it.start until it.end }
        assertEquals(next, word.start)
        assertNotEquals(0, word.start)
        assertTrue(layout.words.indexOf(word) != 0)
        val lineOfNext = layout.lines.indexOfFirst { next in it.start until it.end }
        assertTrue(lineOfNext >= 0)
        assertNotEquals(lineOfNext, indexed.text.substring(0, next).count { it == '.' })
    }
}
