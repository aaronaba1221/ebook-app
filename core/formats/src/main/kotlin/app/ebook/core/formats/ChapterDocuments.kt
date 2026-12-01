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
    private val script = Regex("(?is)<script\\b[^>]*>.*?</script>")
    private val iframe = Regex("(?is)<iframe\\b[^>]*>.*?</iframe>")
    private val handler = Regex("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")

    fun parse(html: String): ChapterDocument {
        val plain = StringBuilder()
        var i = 0
        while (i < html.length) {
            if (html[i] == '<') {
                val close = html.indexOf('>', i)
                if (close < 0) break
                i = close + 1
                continue
            }
            if (html.startsWith("&", i)) {
                val semi = html.indexOf(';', i)
                if (semi > i && semi - i <= 8) {
                    plain.append(decodeEntity(html.substring(i, semi + 1)))
                    i = semi + 1
                    continue
                }
            }
            plain.append(html[i])
            i++
        }
        val text = plain.toString()
        val words = Regex("\\S+").findAll(text).map { ChapterWord(it.range.first, it.range.last + 1) }.toList()
        return ChapterDocument(text, words)
    }

    /**
     * Wraps each word in an anchor the WebView client intercepts.
     * Book scripts and inline handlers are removed so the page cannot run code.
     */
    fun withWordLinks(html: String): String {
        val noScript = script.replace(html, "")
        val noFrame = iframe.replace(noScript, "")
        val stripped = handler.replace(noFrame, "")
        val doc = parse(stripped)
        if (doc.words.isEmpty()) return stripped
        val spans = wordHtmlSpans(stripped, doc.words.size)
        if (spans.size != doc.words.size) return stripped
        val out = StringBuilder(stripped.length + doc.words.size * 48)
        var cursor = 0
        for (n in spans.indices) {
            val span = spans[n]
            val word = doc.words[n]
            out.append(stripped, cursor, span.first)
            out.append("<a class=\"ebook-word\" href=\"ebook://word/")
            out.append(word.start)
            out.append("\" data-s=\"")
            out.append(word.start)
            out.append("\">")
            out.append(stripped, span.first, span.last + 1)
            out.append("</a>")
            cursor = span.last + 1
        }
        out.append(stripped, cursor, stripped.length)
        return out.toString()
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

    private fun wordHtmlSpans(html: String, expected: Int): List<IntRange> {
        val spans = ArrayList<IntRange>(expected)
        var i = 0
        var wordStart = -1
        var inWord = false
        while (i < html.length) {
            if (html[i] == '<') {
                if (inWord) {
                    spans.add(wordStart until i)
                    inWord = false
                }
                val close = html.indexOf('>', i)
                if (close < 0) break
                i = close + 1
                continue
            }
            val entity = html.startsWith("&", i) && html.indexOf(';', i).let { it > i && it - i <= 8 }
            val ch = if (entity) {
                val semi = html.indexOf(';', i)
                decodeEntity(html.substring(i, semi + 1))
            } else {
                html[i]
            }
            val next = if (entity) html.indexOf(';', i) + 1 else i + 1
            if (ch.isWhitespace()) {
                if (inWord) {
                    spans.add(wordStart until i)
                    inWord = false
                }
            } else if (!inWord) {
                wordStart = i
                inWord = true
            }
            i = next
        }
        if (inWord) spans.add(wordStart until html.length)
        return spans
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
