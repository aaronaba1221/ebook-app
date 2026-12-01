// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

class SpeakableTextNormalizerTest {
    private val n = BasicSpeakableTextNormalizer()

    @Test fun collapsesWhitespaceAndDropsSoftHyphens() {
        val src = "  Hello,\u00A0\n  won\u00ADder\u200Bful   world. "
        assertEquals("Hello, wonderful world.", n.normalize(src).text)
    }

    @Test fun mapsRangesBackToSource() {
        val src = "One  won\u00ADder  two"
        val norm = n.normalize(src)
        assertEquals("One wonder two", norm.text)
        val word = norm.text.indexOf("wonder")
        val back = norm.toSource(TextRange(word, word + "wonder".length))
        assertEquals("won\u00ADder", src.substring(back.start, back.end))
    }

    @Test fun mapsASourceOffsetIntoNormalisedText() {
        val src = "One  won\u00ADder"
        val norm = n.normalize(src)
        assertEquals(0, norm.toNormalized(0))
        val wonder = norm.text.indexOf("wonder")
        assertEquals(wonder, norm.toNormalized(src.indexOf("won")))
    }

    @Test fun segmentsSentences() {
        val text = "It was late. Was it? Yes!"
        val s = BreakIteratorSentenceSegmenter().sentences(text, Locale.ENGLISH).map { text.substring(it.start, it.end) }
        assertEquals(listOf("It was late.", "Was it?", "Yes!"), s)
    }
}
