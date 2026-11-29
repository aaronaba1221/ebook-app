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

/**
 * Sentence splitter used as the TTS synthesis unit.
 *
 * Uses [java.text.BreakIterator.getSentenceInstance], which works on the JVM (unit tests) and on Android,
 * where `java.text.BreakIterator` is ICU-backed
 * ([BreakIterator](https://developer.android.com/reference/java/text/BreakIterator)).
 *
 * Extra rules on top of BreakIterator, because the JDK 21 iterator (probed 2026-11-29) does not treat
 * "Mr. Smith went home." as one sentence, and does not break on a blank line:
 *  - blank lines (LF, CRLF, or CR, plus optional horizontal space) are hard paragraph boundaries
 *  - a sentence whose last token is a short honorific ("Mr.", "Dr.", …) is merged with the following
 *    sentence, so "Hello, Mr. Smith went home." stays one utterance
 *  - leading and trailing whitespace are trimmed from each range (ranges stay half-open UTF-16 offsets
 *    into the input)
 *
 * Production may later swap in [android.icu.text.BreakIterator] if S22 measurements diverge; see
 * `docs/read-aloud/DESIGN.md`.
 */
class BreakIteratorSentenceSegmenter(
    private val honorifics: Set<String> = DEFAULT_HONORIFICS,
) : SentenceSegmenter {

    override fun sentences(text: String, locale: Locale): List<TextRange> {
        if (text.isEmpty()) return emptyList()
        val raw = mutableListOf<TextRange>()
        for (para in paragraphRanges(text)) {
            raw += breaksIn(text, para.start, para.end, locale)
        }
        return mergeHonorifics(text, raw)
    }

    private fun breaksIn(text: String, from: Int, to: Int, locale: Locale): List<TextRange> {
        if (from >= to) return emptyList()
        val slice = text.substring(from, to)
        val it = BreakIterator.getSentenceInstance(locale)
        it.setText(slice)
        val result = mutableListOf<TextRange>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            trimRange(slice, start, end)?.let { (s, e) -> result += TextRange(from + s, from + e) }
            start = end
            end = it.next()
        }
        return result
    }

    private fun mergeHonorifics(text: String, ranges: List<TextRange>): List<TextRange> {
        if (ranges.size <= 1) return ranges
        val out = mutableListOf<TextRange>()
        var i = 0
        while (i < ranges.size) {
            var end = ranges[i].end
            var j = i
            while (j < ranges.size - 1 && isHonorific(text, ranges[j])) {
                j++
                end = ranges[j].end
            }
            val start = ranges[i].start
            if (end > start) out += TextRange(start, end)
            i = j + 1
        }
        return out
    }

    private fun isHonorific(text: String, range: TextRange): Boolean {
        val s = text.substring(range.start, range.end).trim().lowercase()
        if (s.isEmpty()) return false
        // The whole span ("Mr.") or a trailing token ("Hello, Mr.").
        if (s in honorifics) return true
        return s.substringAfterLast(' ') in honorifics
    }

    companion object {
        /** Lower-case, including the trailing period. Conservative title list only (not "etc."). */
        val DEFAULT_HONORIFICS: Set<String> = setOf(
            "mr.", "mrs.", "ms.", "mz.", "dr.", "prof.", "sr.", "jr.", "st.", "rev.",
            "lt.", "col.", "gen.", "sgt.", "capt.",
        )

        /** Blank line: LF, CRLF, or CR, with optional spaces/tabs/NBSP between the two breaks. */
        private val PARAGRAPH_BREAK = Regex("(?:\r\n|\n|\r)[ \t\u00A0]*(?:\r\n|\n|\r)")

        internal fun paragraphRanges(text: String): List<TextRange> {
            val result = mutableListOf<TextRange>()
            var start = 0
            for (m in PARAGRAPH_BREAK.findAll(text)) {
                if (m.range.first > start) result += TextRange(start, m.range.first)
                start = m.range.last + 1
            }
            if (start < text.length) result += TextRange(start, text.length)
            return result
        }

        internal fun trimRange(text: String, start: Int, end: Int): Pair<Int, Int>? {
            var s = start
            var e = end
            while (s < e && text[s].isWhitespace()) s++
            while (e > s && text[e - 1].isWhitespace()) e--
            return if (e > s) s to e else null
        }
    }
}
