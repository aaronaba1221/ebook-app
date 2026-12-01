// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.core.model.TextRange

/**
 * Piper-compatible split: `.` `!` `?` end a sentence, `,` `;` `:` do not.
 *
 * The sentence remains the seek and word-highlight unit. Long sentences are
 * subdivided for synthesis by [ClauseSplitter]; that split is not a new sentence.
 */
object SentenceSplitter {
    private val ABBR = setOf(
        "mr", "mrs", "ms", "dr", "prof", "st", "vs", "sr", "jr", "etc", "e.g", "i.e",
        "no", "col", "gen", "capt", "lt", "mt",
    )

    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            sb.append(c)
            i++
            if (c == '.' || c == '!' || c == '?') {
                while (i < n && (text[i] == '.' || text[i] == '!' || text[i] == '?' ||
                        text[i] == '"' || text[i] == '\'' || text[i] == '”' || text[i] == '’' || text[i] == ')')
                ) {
                    sb.append(text[i])
                    i++
                }
                val atEnd = i >= n
                val nextWs = !atEnd && text[i].isWhitespace()
                if (atEnd || nextWs) {
                    if (c == '.' && !atEnd && isAbbrev(sb)) continue
                    val s = sb.toString().trim()
                    if (s.isNotEmpty()) out.add(s)
                    sb.setLength(0)
                    while (i < n && text[i].isWhitespace()) i++
                }
            }
        }
        val rest = sb.toString().trim()
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /**
     * Same pieces as [split], as half-open ranges into [text].
     * Offsets match the trimmed sentence strings, so clause timings can be shifted
     * back onto the original utterance.
     */
    fun spans(text: String): List<TextRange> {
        val parts = split(text)
        val out = ArrayList<TextRange>(parts.size)
        var from = 0
        for (part in parts) {
            val at = text.indexOf(part, from)
            if (at < 0) continue
            out.add(TextRange(at, at + part.length))
            from = at + part.length
        }
        return out
    }

    private fun isAbbrev(sb: StringBuilder): Boolean {
        var e = sb.length - 1
        while (e >= 0 && sb[e] == '.') e--
        var b = e
        while (b >= 0 && (sb[b].isLetter() || sb[b] == '.')) b--
        val w = sb.substring(b + 1, e + 1).lowercase()
        return w in ABBR || (w.length == 1 && w[0].isLetter())
    }
}
