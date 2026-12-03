// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * Keeps one WebView to a section of about [MAX_CHARS] characters.
 * Headings start a new section. A heading-less block that is still too long
 * is cut on paragraph boundaries, then on a hard character limit.
 */
internal object ChapterSplit {
    const val MAX_CHARS = 80_000

    data class Section(val title: String, val text: String)

    data class HtmlSlice(val title: String, val html: String)

    fun plain(fallbackTitle: String, text: String): List<Section> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return listOf(Section(fallbackTitle, ""))
        return splitPlainHeadings(fallbackTitle, normalized).flatMap { pack(it.title, it.text) }
    }

    fun htmlSlices(fallbackTitle: String, html: String): List<HtmlSlice> {
        val marks = Regex("(?is)<h([1-3])\\b[^>]*>(.*?)</h\\1>").findAll(html).toList()
        if (marks.isEmpty()) return listOf(HtmlSlice(fallbackTitle, html))
        val out = mutableListOf<HtmlSlice>()
        val preamble = html.substring(0, marks.first().range.first).trim()
        if (htmlToText(preamble).isNotBlank()) out += HtmlSlice(fallbackTitle, preamble)
        marks.forEachIndexed { index, mark ->
            val end = marks.getOrNull(index + 1)?.range?.first ?: html.length
            val title = htmlToText(matchTitle(match.groupValues[2])).ifBlank { "$fallbackTitle ${index + 1}" }
            out += HtmlSlice(title, html.substring(match.range.first, end))
        }
        return out.ifEmpty { listOf(HtmlSlice(fallbackTitle, html)) }
    }

    private fun matchTitle(inner: String): String = inner

    private fun splitPlainHeadings(fallbackTitle: String, text: String): List<Section> {
        val lines = text.split('\n')
        val out = mutableListOf<Section>()
        var title = fallbackTitle
        val body = StringBuilder()
        fun flush() {
            val value = body.toString().trim()
            if (value.isNotEmpty()) out += Section(title, value)
            body.setLength(0)
        }
        for (line in lines) {
            if (isHeading(line)) {
                flush()
                title = line.trim().trimStart('#').trim()
            } else {
                if (body.isNotEmpty()) body.append('\n')
                body.append(line)
            }
        }
        flush()
        return out.ifEmpty { listOf(Section(fallbackTitle, text.trim())) }
    }

    private fun isHeading(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.length !in 1..80) return false
        if (trimmed.startsWith("#")) return true
        return trimmed.matches(Regex("(?i)(chapter|part|book)\\s+(\\d+|[ivxlc]+)\\b.*"))
    }

    private fun pack(title: String, text: String): List<Section> {
        if (text.length <= MAX_CHARS) return listOf(Section(title, text))
        val paragraphs = text.split(Regex("\n{2,}"))
        val out = mutableListOf<Section>()
        val buffer = StringBuilder()
        var part = 1
        fun label(): String = if (out.isEmpty()) title else "$title ($part)"
        fun flush() {
            if (buffer.isEmpty()) return
            out += Section(label(), buffer.toString().trim())
            buffer.setLength(0)
            part++
        }
        for (paragraph in paragraphs) {
            val piece = paragraph.trim()
            if (piece.isEmpty()) continue
            if (piece.length > MAX_CHARS) {
                flush()
                var at = 0
                while (at < piece.length) {
                    val end = (at + MAX_CHARS).coerceAtMost(piece.length)
                    out += Section(label(), piece.substring(at, end).trim())
                    part++
                    at = end
                }
                continue
            }
            if (buffer.isNotEmpty() && buffer.length + piece.length + 2 > MAX_CHARS) flush()
            if (buffer.isNotEmpty()) buffer.append("\n\n")
            buffer.append(piece)
        }
        flush()
        return out.ifEmpty { listOf(Section(title, text.take(MAX_CHARS))) }
    }
}

internal fun chaptersFromPlain(title: String, text: String): List<EpubChapter> =
    ChapterSplit.plain(title, text).map { section ->
        EpubChapter(section.title, xhtmlDocument(section.title, paragraphsToHtml(section.text)), section.text)
    }

internal fun chaptersFromHtml(title: String, html: String): List<EpubChapter> =
    ChapterSplit.htmlSlices(title, html).flatMap { slice ->
        val text = htmlToText(slice.html).trim()
        if (text.length <= ChapterSplit.MAX_CHARS) {
            listOf(EpubChapter(slice.title, xhtmlDocument(slice.title, slice.html), text))
        } else {
            chaptersFromPlain(slice.title, text)
        }
    }
