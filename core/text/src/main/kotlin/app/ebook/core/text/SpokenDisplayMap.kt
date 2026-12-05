// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange

/**
 * One map from the text that is spoken back to the text on the page.
 *
 * Numbers and a short abbreviation list are expanded for speech. Every spoken character
 * remembers the display offset it came from, so a longer spoken form ("forty-two", "Doctor")
 * still highlights the original token ("42", "Dr.") and does not walk into the next word.
 */
class SpokenDisplayMap(val spoken: String, private val displayAt: IntArray) {
    init {
        require(displayAt.size == spoken.length + 1) {
            "display map must have spoken.length + 1 entries"
        }
    }

    fun toDisplay(range: TextRange): TextRange {
        require(range.end <= spoken.length) { "range $range outside spoken text of length ${spoken.length}" }
        val start = displayAt[range.start]
        val end = if (range.length == 0) start else displayEnd(range.end)
        return TextRange(start, maxOf(start, end))
    }

    /** First spoken index whose display offset is at or after [displayOffset]. */
    fun toSpoken(displayOffset: Int): Int {
        if (spoken.isEmpty()) return 0
        if (displayOffset <= displayAt.first()) return 0
        if (displayOffset >= displayAt.last()) return spoken.length
        var lo = 0
        var hi = displayAt.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (displayAt[mid] < displayOffset) lo = mid + 1 else hi = mid
        }
        return lo.coerceAtMost(spoken.length)
    }

    private fun displayEnd(spokenEndExclusive: Int): Int {
        val previous = displayAt[spokenEndExclusive - 1]
        // An expansion stores the token start on each spoken char. The token's
        // display end is the next higher offset, not the end of the page.
        // A sentence that ended inside a word was otherwise stretched to the
        // last character, so every later tap resolved to sentence 0.
        for (index in spokenEndExclusive until displayAt.size) {
            if (displayAt[index] > previous) return displayAt[index]
        }
        return displayAt.last()
    }

    companion object {
        private val normalizer = BasicSpeakableTextNormalizer()
        private val abbreviations = mapOf(
            "mr." to "Mister",
            "mrs." to "Missus",
            "ms." to "Miz",
            "dr." to "Doctor",
            "prof." to "Professor",
            "st." to "Saint",
        )
        private val ones = arrayOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen",
        )
        private val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

        fun of(display: String): SpokenDisplayMap {
            val normalized = normalizer.normalize(display)
            val spoken = StringBuilder()
            val map = ArrayList<Int>()
            val text = normalized.text
            var i = 0
            while (i < text.length) {
                val token = tokenAt(text, i)
                if (token == null) {
                    spoken.append(text[i])
                    map += normalized.toSource(TextRange(i, i + 1)).start
                    i++
                    continue
                }
                val original = text.substring(token.start, token.end)
                val source = normalized.toSource(TextRange(token.start, token.end))
                val expanded = expand(original)
                if (expanded == original && source.length == expanded.length) {
                    for (offset in expanded.indices) {
                        spoken.append(expanded[offset])
                        map += source.start + offset
                    }
                } else {
                    repeat(expanded.length) { map += source.start }
                    spoken.append(expanded)
                }
                i = token.end
            }
            map += display.length
            return SpokenDisplayMap(spoken.toString(), map.toIntArray())
        }

        private data class Tok(val start: Int, val end: Int)

        private fun tokenAt(text: String, index: Int): Tok? {
            if (index >= text.length || text[index].isWhitespace()) return null
            if (index > 0 && !text[index - 1].isWhitespace()) return null
            var end = index
            while (end < text.length && !text[end].isWhitespace()) end++
            return Tok(index, end)
        }

        private fun expand(token: String): String {
            abbreviations[token.lowercase()]?.let { return it }
            if (token.length in 1..3 && token.all { it.isDigit() }) {
                token.toIntOrNull()?.let { return cardinal(it) }
            }
            return token
        }

        fun cardinal(n: Int): String {
            if (n < 0) return n.toString()
            if (n < 20) return ones[n]
            if (n < 100) {
                val ten = tens[n / 10]
                val one = n % 10
                return if (one == 0) ten else "$ten-${ones[one]}"
            }
            if (n < 1000) {
                val head = "${ones[n / 100]} hundred"
                val rest = n % 100
                return if (rest == 0) head else "$head ${cardinal(rest)}"
            }
            return n.toString()
        }
    }
}
