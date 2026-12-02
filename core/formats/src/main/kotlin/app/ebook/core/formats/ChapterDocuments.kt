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
        val out = StringBuilder(stripped.length + 64)
        var i = 0
        var plain = 0
        var wordStart = -1
        var inWord = false
        fun openAnchor() {
            out.append("<a class=\"ebook-word\" href=\"ebook://word/")
            out.append(wordStart)
            out.append("\" data-s=\"")
            out.append(wordStart)
            out.append("\">")
        }
        fun closeAnchor() {
            if (inWord) out.append("</a>")
        }
        while (i < stripped.length) {
            if (stripped[i] == '<') {
                val end = stripped.indexOf('>', i)
                if (end < 0) break
                if (inWord) closeAnchor()
                out.append(stripped, i, end + 1)
                if (inWord) openAnchor()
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
                closeAnchor()
                inWord = false
                out.append(stripped, i, next)
            } else {
                if (!inWord) {
                    wordStart = plain
                    inWord = true
                    openAnchor()
                }
                out.append(stripped, i, next)
            }
            plain++
            i = next
        }
        closeAnchor()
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

    private fun decodeEntity(token: String): Char = when (token.lowercase()) {
        "&amp;" -> '&'
        "&lt;" -> '<'
        "&gt;" -> '>'
        "&quot;" -> '"'
        "&nbsp;" -> ' '
        else -> ' '
    }
}
