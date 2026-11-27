// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange
import java.text.BreakIterator
import java.util.Locale

/**
 * Minimal v1 normaliser: drops soft hyphens (U+00AD) and zero-width chars, maps NBSP and other spaces to ' ',
 * collapses whitespace runs, trims. Number/abbreviation expansion belongs to Echo's Kotlin frontend (later).
 */
class BasicSpeakableTextNormalizer : SpeakableTextNormalizer {
    override val version: Int = 1

    override fun normalize(source: String): NormalizedText {
        val out = StringBuilder(source.length)
        val map = ArrayList<Int>(source.length + 1)
        var pendingSpaceAt = -1
        for (i in source.indices) {
            val c = source[i]
            when {
                c == '\u00AD' || c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF' -> Unit
                c.isWhitespace() || c == '\u00A0' || c == '\u202F' -> if (out.isNotEmpty() && pendingSpaceAt < 0) pendingSpaceAt = i
                else -> {
                    if (pendingSpaceAt >= 0) {
                        out.append(' ')
                        map.add(pendingSpaceAt)
                        pendingSpaceAt = -1
                    }
                    out.append(c)
                    map.add(i)
                }
            }
        }
        map.add(source.length)
        return NormalizedText(out.toString(), map.toIntArray())
    }
}

/** java.text.BreakIterator works on the JVM and on Android (ICU-backed there). */
class BreakIteratorSentenceSegmenter : SentenceSegmenter {
    override fun sentences(text: String, locale: Locale): List<TextRange> {
        val it = BreakIterator.getSentenceInstance(locale)
        it.setText(text)
        val result = mutableListOf<TextRange>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            var e = end
            while (e > start && text[e - 1].isWhitespace()) e--
            if (e > start) result += TextRange(start, e)
            start = end
            end = it.next()
        }
        return result
    }
}
