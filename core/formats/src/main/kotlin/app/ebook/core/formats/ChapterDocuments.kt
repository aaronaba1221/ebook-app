// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * Visible text of one chapter HTML file, and word anchors the reader can hit-test
 * without enabling JavaScript. Offsets are UTF-16 indexes into [plain].
 */
data class ChapterWord(val start: Int, val end: Int)

data class ChapterDocument(
    val plain: String,
    val words: List<ChapterWord>,
)

object ChapterDocuments {
    private val skippedElements = setOf("head", "title", "style", "script", "noscript")

    fun parse(html: String): ChapterDocument {
        val source = HtmlSanitizer.sanitize(html)
        val plain = StringBuilder()
        var i = 0
        while (i < source.length) {
            if (source[i] == '<') {
                val skip = skippedRegionEnd(source, i)
                if (skip != null) {
                    i = skip
                    continue
                }
                val close = source.indexOf('>', i)
                if (close < 0) break
                i = close + 1
                continue
            }
            if (source.startsWith("&", i)) {
                val semi = source.indexOf(';', i)
                if (semi > i && semi - i <= 8) {
                    plain.append(decodeEntity(source.substring(i, semi + 1)))
                    i = semi + 1
                    continue
                }
            }
            plain.append(source[i])
            i++
        }
        val text = plain.toString()
        val words = Regex("\\S+").findAll(text).map { ChapterWord(it.range.first, it.range.last + 1) }.toList()
        return ChapterDocument(text, words)
    }

    /**
     * Wraps each visible word in an anchor the WebView client intercepts.
     * Book scripts and inline handlers are removed. Head, title, style, and
     * script regions are copied through unchanged so they are not spoken and
     * do not get word anchors inside the CSS.
     */
    fun withWordLinks(html: String): String {
        val stripped = HtmlSanitizer.sanitize(html)
        val out = StringBuilder(stripped.length + 64)
        var i = 0
        var plain = 0
        var wordStart = -1
        var inWord = false
        val piece = StringBuilder()
        fun flushPiece() {
            if (!inWord || piece.isEmpty()) return
            out.append("<a class=\"ebook-word\" href=\"ebook://word/")
            out.append(wordStart)
            out.append("\" data-s=\"")
            out.append(wordStart)
            out.append("\" data-e=\"")
            out.append(plain)
            out.append("\">")
            out.append(piece)
            out.append("</a>")
            piece.setLength(0)
        }
        while (i < stripped.length) {
            if (stripped[i] == '<') {
                val skip = skippedRegionEnd(stripped, i)
                if (skip != null) {
                    flushPiece()
                    inWord = false
                    out.append(stripped, i, skip)
                    i = skip
                    continue
                }
                val end = stripped.indexOf('>', i)
                if (end < 0) break
                flushPiece()
                out.append(stripped, i, end + 1)
                i = end + 1
                continue
            }
            val next = if (stripped.startsWith("&", i)) {
                val semi = stripped.indexOf(';', i)
                if (semi > i && semi - i <= 8) semi + 1 else i + 1
            } else {
                i + 1
            }
            val ch = if (next == i + 1) stripped[i] else decodeEntity(stripped.substring(i, next))
            if (ch.isWhitespace()) {
                flushPiece()
                inWord = false
                out.append(stripped, i, next)
            } else {
                if (!inWord) {
                    wordStart = plain
                    inWord = true
                }
                piece.append(stripped, i, next)
            }
            plain++
            i = next
        }
        flushPiece()
        return out.toString()
    }

    /**
     * End index (exclusive) of a region that is not visible text, or null when [start]
     * is an ordinary tag. Skips comments, head, title, style, script, and noscript.
     */
    internal fun skippedRegionEnd(html: String, start: Int): Int? {
        if (start >= html.length || html[start] != '<') return null
        if (html.startsWith("<!--", start)) {
            val end = html.indexOf("-->", start + 4)
            return if (end < 0) html.length else end + 3
        }
        val name = elementName(html, start) ?: return null
        if (name !in skippedElements) return null
        if (name == "head") {
            val body = indexOfIgnoreCase(html, "<body", start + 1)
            val close = indexOfIgnoreCase(html, "</head", start + 1)
            if (close >= 0 && (body < 0 || close < body)) {
                val gt = html.indexOf('>', close)
                return if (gt < 0) html.length else gt + 1
            }
            if (body >= 0) return body
            val gt = html.indexOf('>', start)
            return if (gt < 0) html.length else gt + 1
        }
        val close = "</$name"
        var from = start + name.length + 1
        while (from < html.length) {
            val found = indexOfIgnoreCase(html, close, from)
            if (found < 0) return html.length
            val after = found + close.length
            if (after >= html.length || !html[after].isLetterOrDigit()) {
                val gt = html.indexOf('>', after)
                return if (gt < 0) html.length else gt + 1
            }
            from = after
        }
        return html.length
    }

    private fun elementName(html: String, start: Int): String? {
        var i = start + 1
        if (i >= html.length || !html[i].isLetter()) return null
        val begin = i
        i++
        while (i < html.length && (html[i].isLetterOrDigit() || html[i] == '-')) i++
        return html.substring(begin, i).lowercase()
    }

    private fun indexOfIgnoreCase(html: String, needle: String, from: Int): Int {
        var i = from
        val last = html.length - needle.length
        while (i <= last) {
            if (html.regionMatches(i, needle, 0, needle.length, ignoreCase = true)) return i
            i++
        }
        return -1
    }

    /** Apply highlight classes without re-inlining images. [wordStart] is a plain-text offset. */
    fun mark(linkedHtml: String, wordStart: Int?, sentenceStarts: Set<Int>): String {
        val wordClass = Regex("(<a class=\"ebook-word)(?: mark| sent)*(\" href=\"ebook://word/(\\d+)\")")
        return wordClass.replace(linkedHtml) { match ->
            val start = match.groupValues[3].toIntOrNull()
            val classes = buildString {
                append("ebook-word")
                if (start != null && start == wordStart) append(" mark")
                if (start != null && start in sentenceStarts) append(" sent")
            }
            "<a class=\"$classes${match.groupValues[2]}"
        }
    }

    private fun decodeEntity(token: String): Char = when (token.lowercase()) {
        "&amp;" -> '&'
        "&lt;" -> '<'
        "&gt;" -> '>'
        "&quot;" -> '"'
        "&nbsp;" -> ' '
        else -> ' '
    }
}
