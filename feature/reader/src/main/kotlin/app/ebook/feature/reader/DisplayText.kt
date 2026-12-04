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
    ): List<PlannedDecoration> {
        if (text.isEmpty()) return emptyList()
        val at = offset.coerceIn(0, text.lastIndex)
        val sentence = sentences.firstOrNull { at in it }
            ?: (at until (at + 1).coerceAtMost(text.length))
        val planned = mutableListOf<PlannedDecoration>()
        if (wordMark) planned += PlannedDecoration("word", DecorationKind.WORD, wordRange(text, at))
        planned += PlannedDecoration("sentence", DecorationKind.SENTENCE, sentence)
        if (lineBand) {
            val lineStart = text.lastIndexOf('\n', at).let { if (it < 0) 0 else it + 1 }
            val lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            planned += PlannedDecoration("line", DecorationKind.LINE, lineStart until lineEnd.coerceAtLeast(lineStart))
        }
        return planned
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
