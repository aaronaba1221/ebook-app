// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.ReaderColors

/**
 * Read-aloud word highlight. The fill AND the text colour come from ONE SpanStyle computed from ONE state, so they
 * swap in the same frame (no separate animateColorAsState per property, which could show light-on-light for a frame).
 */
object ReadAloudHighlight {
    /** Span for the current word, or null for [HighlightStyle.OFF]. */
    fun wordSpan(style: HighlightStyle, colors: ReaderColors): SpanStyle? = when (style) {
        // STUB: rectangular background; the rounded pill (drawBehind from TextLayoutResult) comes with the Readium overlay.
        HighlightStyle.PILL -> SpanStyle(background = Color(colors.readerHighlight), color = Color(colors.onReaderHighlight))
        HighlightStyle.UNDERLINE -> SpanStyle(color = Color(colors.text), textDecoration = TextDecoration.Underline)
        HighlightStyle.OFF -> null
    }

    /** Optional faint tint behind the current sentence (setting "Tint current sentence", off by default). */
    fun sentenceSpan(settings: HighlightSettings, colors: ReaderColors): SpanStyle? =
        if (settings.tintCurrentSentence) SpanStyle(background = Color(colors.readerHighlight).copy(alpha = 0.12f)) else null

    fun annotate(text: String, sentence: TextRange?, word: TextRange?, settings: HighlightSettings, colors: ReaderColors): AnnotatedString =
        buildAnnotatedString {
            append(text)
            sentenceSpan(settings, colors)?.let { s -> sentence?.let { addStyle(s, it.start, it.end) } }
            wordSpan(settings.style, colors)?.let { s -> word?.let { addStyle(s, it.start, it.end) } }
        }
}

/** STUB preview surface for the highlight (the real one is an overlay on the Readium navigator). */
@Composable
fun ReadAloudText(text: String, sentence: TextRange?, word: TextRange?, settings: HighlightSettings, colors: ReaderColors, modifier: Modifier = Modifier) {
    val annotated = remember(text, sentence, word, settings, colors) { ReadAloudHighlight.annotate(text, sentence, word, settings, colors) }
    Text(annotated, color = Color(colors.text), modifier = modifier)
}
