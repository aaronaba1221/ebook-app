// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class SentenceSegmenterTest {
    private val seg = BreakIteratorSentenceSegmenter()
    private val locale = Locale.ENGLISH

    private fun texts(source: String): List<String> =
        seg.sentences(source, locale).map { source.substring(it.start, it.end) }

    @Test fun splitsSimpleEnglishSentencesAndTrims() {
        val text = "It was late. Was it? Yes!"
        assertEquals(listOf("It was late.", "Was it?", "Yes!"), texts(text))
    }

    @Test fun trimsLeadingAndTrailingWhitespace() {
        val text = "  Hello world.  Next."
        assertEquals(listOf("Hello world.", "Next."), texts(text))
    }

    @Test fun emptyAndWhitespaceOnlyAreEmpty() {
        assertTrue(seg.sentences("", locale).isEmpty())
        assertTrue(seg.sentences("   \n\n  ", locale).isEmpty())
    }

    @Test fun textWithoutTerminatorIsOneSentence() {
        val text = "No terminator at all"
        assertEquals(listOf(text), texts(text))
    }

    @Test fun keepsDecimalNumbersTogether() {
        val text = "The value is 3.14 today."
        assertEquals(listOf(text), texts(text))
    }

    @Test fun mergesHonorificAbbreviatedTitles() {
        val text = "Mr. Smith went home. Dr. Jones agreed."
        assertEquals(listOf("Mr. Smith went home.", "Dr. Jones agreed."), texts(text))
    }

    @Test fun blankLineIsAHardParagraphBoundary() {
        val text = "Chapter heading\n\nIt was late."
        assertEquals(listOf("Chapter heading", "It was late."), texts(text))
    }

    @Test fun rangesAreHalfOpenUtf16OffsetsIntoTheInput() {
        val text = "Hi. You."
        val ranges = seg.sentences(text, locale)
        assertEquals(2, ranges.size)
        assertEquals("Hi.", text.substring(ranges[0].start, ranges[0].end))
        assertEquals("You.", text.substring(ranges[1].start, ranges[1].end))
        assertEquals(0, ranges[0].start)
        assertEquals(3, ranges[0].end)
        assertEquals(text.length, ranges[1].end)
    }

    @Test fun honorificAtEndOfTextStaysOneSentence() {
        assertEquals(listOf("Hello, Mr."), texts("Hello, Mr."))
    }

    @Test fun honorificAfterOtherWordsMergesWithTheFollowingSentence() {
        val text = "Hello, Mr. Smith went home."
        assertEquals(listOf("Hello, Mr. Smith went home."), texts(text))
    }

    @Test fun crlfBlankLineIsAHardParagraphBoundary() {
        val text = "Chapter heading\r\n\r\nIt was late."
        assertEquals(listOf("Chapter heading", "It was late."), texts(text))
    }
}
