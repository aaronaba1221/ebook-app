// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderPalettes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ReadAloudHighlightTest {
    @Test fun pillSetsFillAndTextColourInOneSpan() {
        for (t in PageTheme.entries) {
            val c = ReaderPalettes.of(t)
            val s = ReadAloudHighlight.wordSpan(HighlightStyle.PILL, c)!!
            assertEquals(Color(c.readerHighlight), s.background, t.name)
            assertEquals(Color(c.onReaderHighlight), s.color, t.name)
        }
    }

    @Test fun underlineAndOff() {
        val c = ReaderPalettes.dark
        assertEquals(TextDecoration.Underline, ReadAloudHighlight.wordSpan(HighlightStyle.UNDERLINE, c)!!.textDecoration)
        assertNull(ReadAloudHighlight.wordSpan(HighlightStyle.OFF, c))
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
