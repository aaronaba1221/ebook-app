// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.ui.graphics.Color
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderPalettes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChapterAdvanceTest {
    @Test fun playbackContinuesOnlyWhileAChapterRemains() {
        assertEquals(1, ChapterAdvance.next(0, 3) as Int?)
        assertEquals(null as Int?, ChapterAdvance.next(2, 3))
        assertEquals(null as Int?, ChapterAdvance.next(-1, 3))
    }

    @Test fun aSentenceWindowAdvancesPastNineAndAcrossAChapterWhenContinuing() {
        val inside = SentenceWindow.advance(8, 20, chapterIndex = 0, chapterCount = 3, continueReading = false)
        assertEquals(SentenceWindow.Next(0, 9, newChapter = false), inside)
        val boundary = SentenceWindow.advance(19, 20, chapterIndex = 0, chapterCount = 3, continueReading = true)
        assertEquals(SentenceWindow.Next(1, 0, newChapter = true), boundary)
        assertEquals(null, SentenceWindow.advance(19, 20, chapterIndex = 0, chapterCount = 3, continueReading = false))
        assertEquals(null, SentenceWindow.advance(4, 5, chapterIndex = 2, chapterCount = 3, continueReading = true))
    }
}

class ReadAloudHighlightTest {
    @Test fun pillSetsFillAndTextColourInOneSpan() {
        for (t in PageTheme.entries) {
            val c = ReaderPalettes.of(t)
            val s = ReadAloudHighlight.wordSpan(HighlightStyle.PILL, c)!!
            assertEquals(Color(c.readerHighlight), s.background, t.name)
            assertEquals(Color(c.onReaderHighlight), s.color, t.name)
        }
    }

    @Test fun underlineIsAStrokeNotATextDecoration() {
        val c = ReaderPalettes.dark
        val span = ReadAloudHighlight.wordSpan(HighlightStyle.UNDERLINE, c)!!
        assertNull(span.textDecoration)
        assertEquals(3f, ReadAloudMarks.UNDERLINE_STROKE_DP)
        assertEquals(2f, ReadAloudMarks.UNDERLINE_BELOW_BASELINE_DP)
        val css = ReadAloudMarks.css(HighlightSettings(style = HighlightStyle.UNDERLINE), c, density = 1f, motionMs = 80)
        assertTrue(css.contains("text-decoration-thickness:3"))
        assertTrue(css.contains("text-underline-offset:2"))
        assertNull(ReadAloudHighlight.wordSpan(HighlightStyle.OFF, c))
        val line = ReadAloudMarks.css(HighlightSettings(highlightLine = true), c, density = 1f, motionMs = 80)
        assertTrue(line.contains("#ebook-line-band"))
        assertEquals(
            "ebookHighlight(4,0,8,true,true);",
            ReadAloudMarks.highlightCall(4, TextRange(0, 8), lineBand = true, follow = true),
        )
        assertTrue(ReadAloudMarks.SCRIPT.contains("ebookWords"))
        assertTrue(ReadAloudMarks.SCRIPT.contains("viewH * 0.25"))
        assertTrue(ReadAloudMarks.SCRIPT.contains("ebookProgrammaticScroll"))
    }

    @Test fun annotateAddsWordSpanAndOptionalSentenceTint() {
        val text = "One two. Three."
        val plain = ReadAloudHighlight.annotate(text, TextRange(0, 8), TextRange(4, 7), HighlightSettings(), ReaderPalettes.light)
        assertEquals(1, plain.spanStyles.size)
        assertEquals(4, plain.spanStyles[0].start)
        val tinted = ReadAloudHighlight.annotate(text, TextRange(0, 8), TextRange(4, 7), HighlightSettings(tintCurrentSentence = true), ReaderPalettes.light)
        assertEquals(2, tinted.spanStyles.size)
    }
}
