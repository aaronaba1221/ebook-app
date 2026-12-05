// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Narration text built by concatenating the pieces the renderer already displayed.
 * A piece's start offset is its index in that concatenation, so a highlight offset is a display offset.
 * The Readium spike feeds this from the publication content iterator, one segment at a time.
 */
object DisplayText {
    data class Assembled(val text: String, val ranges: List<IntRange>)

    fun assemble(pieces: List<String>): Assembled {
        val ranges = ArrayList<IntRange>(pieces.size)
        val text = buildString {
            for (piece in pieces) {
                if (isNotEmpty() && piece.isNotEmpty() &&
                    !last().isWhitespace() && !piece.first().isWhitespace()
                ) {
                    append('\n')
                }
                val start = length
                append(piece)
                ranges += start until length
            }
        }
        return Assembled(text, ranges)
    }

    /** Sentence ranges inside [text]. The ranges address [text], which is the display string. */
    fun sentences(text: String): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var start = 0
        text.forEachIndexed { index, c ->
            if (c == '.' || c == '!' || c == '?' || c == '\n') {
                val end = index + 1
                if (end > start) out += start until end
                start = end
                while (start < text.length && text[start].isWhitespace()) start++
            }
        }
        if (start < text.length) out += start until text.length
        return out
    }
}

enum class DecorationKind { WORD, SENTENCE, LINE }

data class PlannedDecoration(val id: String, val kind: DecorationKind, val range: IntRange)

/** The text quote a decoration paints. [highlight] is the marked slice, not the span. */
data class HighlightQuote(val before: String?, val highlight: String, val after: String?)

/**
 * Sentence tint and the current-line band for one spoken offset.
 * Both ranges are indexes into the same display string [DisplayText] assembled.
 */
object DecorationPlanner {
    fun plan(
        text: String,
        offset: Int,
        sentences: List<IntRange>,
        lineBand: Boolean,
        wordMark: Boolean = true,
        limit: IntRange? = null,
    ): List<PlannedDecoration> {
        if (text.isEmpty()) return emptyList()
        val at = offset.coerceIn(0, text.lastIndex)
        val focus = focusRange(text, at, sentences, limit)
        val planned = mutableListOf<PlannedDecoration>()
        if (wordMark) {
            planned += PlannedDecoration("word", DecorationKind.WORD, clampTo(wordRange(text, at), focus))
        }
        // Sentence tint and the line band share the focus, so neither can paint the rest of the resource.
        planned += PlannedDecoration("sentence", DecorationKind.SENTENCE, focus)
        if (lineBand) planned += PlannedDecoration("line", DecorationKind.LINE, focus)
        return planned
    }

    /**
     * The current sentence clipped to the current line, and to [limit] when the
     * caller knows which content block contains [at]. A missing newline must not
     * turn the whole chapter into the line.
     */
    fun focusRange(
        text: String,
        at: Int,
        sentences: List<IntRange>,
        limit: IntRange? = null,
    ): IntRange {
        if (text.isEmpty()) return 0 until 0
        val offset = at.coerceIn(0, text.lastIndex)
        var sentence = sentences.firstOrNull { offset in it }
            ?: (offset until (offset + 1).coerceAtMost(text.length))
        var line = lineRange(text, offset)
        if (limit != null && !limit.isEmpty()) {
            sentence = clampTo(sentence, limit)
            line = clampTo(line, limit)
        }
        if (coversAll(line, text) && !coversAll(sentence, text)) line = sentence
        if (coversAll(sentence, text) && !coversAll(line, text)) sentence = line
        return clampTo(sentence, line)
    }

    private fun coversAll(range: IntRange, text: String): Boolean =
        text.isNotEmpty() && !range.isEmpty() && range.first <= 0 && range.last + 1 >= text.length

    /** The line that contains [offset]. A chapter with no newlines is one line. */
    fun lineRange(text: String, offset: Int): IntRange {
        if (text.isEmpty()) return 0 until 0
        val at = offset.coerceIn(0, text.lastIndex)
        val lineStart = text.lastIndexOf('\n', at).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        return lineStart until lineEnd.coerceAtLeast(lineStart)
    }

    private fun clampTo(range: IntRange, limit: IntRange): IntRange {
        if (range.isEmpty()) return limit
        if (limit.isEmpty()) return range
        val start = maxOf(range.first, limit.first)
        val end = minOf(range.last + 1, limit.last + 1)
        return if (end <= start) start until (start + 1).coerceAtMost(limit.last + 1) else start until end
    }

    /**
     * The quote Readium should paint for [wanted] inside one content span.
     * The highlight is only the overlap, so a span whose locator is the whole
     * chapter does not paint the chapter.
     */
    fun quote(spanText: String, spanRange: IntRange, wanted: IntRange): HighlightQuote? {
        if (spanText.isEmpty() || wanted.isEmpty() || spanRange.isEmpty()) return null
        val start = (wanted.first - spanRange.first).coerceIn(0, spanText.length)
        val end = (wanted.last + 1 - spanRange.first).coerceIn(start, spanText.length)
        if (end <= start) return null
        val highlight = spanText.substring(start, end)
        val before = spanText.substring((start - 48).coerceAtLeast(0), start).ifEmpty { null }
        val after = spanText.substring(end, (end + 48).coerceAtMost(spanText.length)).ifEmpty { null }
        return HighlightQuote(before, highlight, after)
    }

    /** The word that contains [offset], used by the pill and the underline. */
    fun wordRange(text: String, offset: Int): IntRange {
        if (text.isEmpty()) return 0 until 0
        val at = offset.coerceIn(0, text.lastIndex)
        var start = at
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        var end = at + 1
        while (end < text.length && !text[end].isWhitespace()) end++
        return start until end
    }
}

/**
 * Scroll mode moves the viewport when the spoken line changes.
 * Paged mode leaves the page where it is and only moves the mark.
 */
object SpokenFollow {
    fun moveViewport(scrollMode: Boolean, playing: Boolean, previousLine: IntRange?, spokenLine: IntRange): Boolean =
        playing && scrollMode && !spokenLine.isEmpty() && spokenLine != previousLine
}

/**
 * Paged mode with Continue off stays on the page that is showing.
 * Speech that has left that page stops instead of reading off the screen.
 */
object OffPageSpeech {
    fun pause(continueReading: Boolean, paged: Boolean, placement: String): Boolean =
        paged && !continueReading && placement == "off"
}

/**
 * First sentence on the page that just became visible.
 * [progression] is the position inside one resource, which is how scroll mode reports a new screen.
 */
object VisibleSpeech {
    fun startOffset(text: String, progression: Double?, highlight: String?): Int {
        if (text.isEmpty()) return 0
        val approx = progression?.let { fraction ->
            (fraction.coerceIn(0.0, 1.0) * text.length).toInt().coerceIn(0, text.lastIndex)
        } ?: 0
        val fromQuote = highlight?.takeIf { it.isNotBlank() }?.let { needle ->
            indexNear(text, needle, approx)
        }
        val point = fromQuote ?: approx
        val sentences = DisplayText.sentences(text)
        return sentences.firstOrNull { point in it }?.first
            ?: sentences.firstOrNull { it.first >= point }?.first
            ?: point
    }

    /** First match of [needle] closest to [near], so a repeated phrase is not the one on an earlier page. */
    fun indexNear(text: String, needle: String, near: Int): Int? {
        if (needle.isEmpty() || text.isEmpty()) return null
        var best: Int? = null
        var at = text.indexOf(needle)
        while (at >= 0) {
            if (best == null || kotlin.math.abs(at - near) < kotlin.math.abs(best - near)) best = at
            at = text.indexOf(needle, at + 1)
        }
        return best
    }

    fun sentenceIndex(text: String, offset: Int): Int {
        val sentences = DisplayText.sentences(text)
        val index = sentences.indexOfFirst { offset in it }
        return if (index >= 0) index else 0
    }

    /**
     * The chapter-opening highlight is left over from the first column. A turn uses a
     * later quote, or waits for the visible-word scan.
     */
    fun quoteForTurn(text: String, progression: Double?, highlight: String?): String? {
        if (highlight.isNullOrBlank() || text.isBlank()) return null
        val at = indexNear(text, highlight, ((progression ?: 0.0) * text.length).toInt()) ?: return null
        if (at <= 1) return null
        return highlight
    }

    /** The word that contains [offset], not the sentence that contains it. */
    fun wordOffset(text: String, offset: Int): Int {
        if (text.isEmpty()) return 0
        val at = offset.coerceIn(0, text.lastIndex)
        return DecorationPlanner.wordRange(text, at).first
    }
}
