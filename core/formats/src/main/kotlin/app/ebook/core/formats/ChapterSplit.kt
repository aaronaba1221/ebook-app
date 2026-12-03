// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File
import java.nio.charset.Charset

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

    private val blockEnd = Regex("(?i)</(p|div|li|h[1-6]|blockquote|section|pre|tr|table)>")

    /** Cuts a heading-less document on block tags and keeps the markup in each piece. */
    fun splitMarkup(fallbackTitle: String, html: String): List<HtmlSlice> {
        if (htmlToText(html).length <= MAX_CHARS) return listOf(HtmlSlice(fallbackTitle, html))
        val ends = blockEnd.findAll(html).map { it.range.last + 1 }.toList()
        if (ends.isEmpty()) return listOf(HtmlSlice(fallbackTitle, html))
        val out = mutableListOf<HtmlSlice>()
        var from = 0
        var part = 1
        val buffer = StringBuilder()
        fun label() = if (out.isEmpty()) fallbackTitle else "$fallbackTitle ($part)"
        fun flush() {
            val piece = buffer.toString().trim()
            if (piece.isNotEmpty()) {
                out += HtmlSlice(label(), piece)
                part++
            }
            buffer.setLength(0)
        }
        for (end in ends) {
            val chunk = html.substring(from, end)
            from = end
            if (buffer.isNotEmpty() && htmlToText(buffer.toString() + chunk).length > MAX_CHARS) flush()
            buffer.append(chunk)
        }
        if (from < html.length) buffer.append(html.substring(from))
        flush()
        return out.ifEmpty { listOf(HtmlSlice(fallbackTitle, html)) }
    }

    /** Reads a text file in lines. The whole file is never held as one byte array. */
    fun readPlain(file: File, fallbackTitle: String): List<Section> {
        val out = mutableListOf<Section>()
        streamPlain(file, fallbackTitle) { out += it }
        return out.ifEmpty { listOf(Section(fallbackTitle, "")) }
    }

    /**
     * Writes each section to its own file and keeps only the first section in memory.
     * A multi-megabyte TXT with no line breaks stays a sequence of [MAX_CHARS] files.
     */
    fun writePlain(file: File, dir: File, fallbackTitle: String): WrittenPlain {
        dir.mkdirs()
        var count = 0
        var first = ""
        streamPlain(file, fallbackTitle) { section ->
            count++
            if (first.isEmpty()) first = section.text
            File(dir, "section-%04d.txt".format(count)).writeText(section.title + "\n" + section.text)
        }
        if (count == 0) {
            count = 1
            File(dir, "section-0001.txt").writeText(fallbackTitle + "\n")
        }
        return WrittenPlain(count, first, dir)
    }

    data class WrittenPlain(val count: Int, val firstText: String, val dir: File)

    private fun streamPlain(file: File, fallbackTitle: String, emit: (Section) -> Unit) {
        val buffer = StringBuilder()
        var title = fallbackTitle
        var emitted = 0
        var part = 1
        fun label() = if (emitted == 0) title else "$title ($part)"
        fun emitSection(text: String) {
            val value = text.trim()
            if (value.isEmpty()) return
            emit(Section(label(), value))
            emitted++
            part++
        }
        fun flush() {
            emitSection(buffer.toString())
            buffer.setLength(0)
        }
        reader(file).use { reader ->
            val buf = CharArray(8 * 1024)
            val line = StringBuilder()
            fun takeLine(text: String) {
                if (isHeading(text)) {
                    flush()
                    title = text.trim().trimStart('#').trim().ifBlank { title }
                    part = 1
                    return
                }
                if (buffer.isNotEmpty() && buffer.length + text.length + 1 > MAX_CHARS) flush()
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(text)
                if (buffer.length >= MAX_CHARS) flush()
            }
            while (true) {
                val n = reader.read(buf)
                if (n < 0) {
                    if (line.isNotEmpty()) takeLine(line.toString())
                    break
                }
                var i = 0
                while (i < n) {
                    val c = buf[i]
                    if (c == '\n') {
                        takeLine(line.toString())
                        line.setLength(0)
                    } else if (c != '\r') {
                        line.append(c)
                        if (line.length >= MAX_CHARS) {
                            takeLine(line.toString())
                            line.setLength(0)
                        }
                    }
                    i++
                }
            }
        }
        flush()
    }

    /** Reads HTML in chunks and splits on headings or block tags without one giant byte array. */
    fun readHtml(file: File, fallbackTitle: String): List<HtmlSlice> =
        reader(file).use { readHtml(it, fallbackTitle) }

    fun readHtml(reader: java.io.Reader, fallbackTitle: String): List<HtmlSlice> {
        val out = mutableListOf<HtmlSlice>()
        streamHtml(reader, fallbackTitle) { out += it }
        return out.ifEmpty { listOf(HtmlSlice(fallbackTitle, "")) }
    }

    /** Same split as [readHtml]. Each slice is handed off and can be dropped, so the whole document is not kept. */
    fun streamHtml(reader: java.io.Reader, fallbackTitle: String, emit: (HtmlSlice) -> Unit) {
        val buffer = StringBuilder()
        var title = fallbackTitle
        var part = 1
        var emitted = false
        fun label() = if (!emitted) title else "$title ($part)"
        fun hand(piece: String) {
            val trimmed = piece.trim()
            if (htmlToText(trimmed).isBlank()) return
            emit(HtmlSlice(label(), trimmed))
            emitted = true
            part++
        }
        val chunk = CharArray(8 * 1024)
        while (true) {
            val read = reader.read(chunk)
            if (read < 0) break
            buffer.append(chunk, 0, read)
            while (buffer.length > MAX_CHARS) {
                val window = buffer.substring(0, MAX_CHARS.coerceAtMost(buffer.length))
                val end = blockEnd.findAll(window).lastOrNull()?.range?.last?.plus(1)
                val cut = if (end != null && end > 0) end else MAX_CHARS.coerceAtMost(buffer.length)
                if (cut <= 0) break
                val piece = buffer.substring(0, cut)
                buffer.delete(0, cut)
                hand(piece)
            }
        }
        val heading = Regex("(?is)<title>(.*?)</title>").find(buffer.toString())?.let { htmlToText(it.groupValues[1]) }?.trim()
        if (!heading.isNullOrBlank() && title == fallbackTitle && !emitted) title = heading
        hand(buffer.toString())
        buffer.setLength(0)
    }

    private fun reader(file: File): java.io.BufferedReader {
        val input = file.inputStream().buffered()
        input.mark(4)
        val bom = ByteArray(3)
        val read = input.read(bom)
        input.reset()
        val charset: Charset
        val skip: Long
        if (read >= 3 && bom[0] == 0xEF.toByte() && bom[1] == 0xBB.toByte() && bom[2] == 0xBF.toByte()) {
            charset = Charsets.UTF_8
            skip = 3
        } else if (read >= 2 && bom[0] == 0xFF.toByte() && bom[1] == 0xFE.toByte()) {
            charset = Charsets.UTF_16LE
            skip = 2
        } else if (read >= 2 && bom[0] == 0xFE.toByte() && bom[1] == 0xFF.toByte()) {
            charset = Charsets.UTF_16BE
            skip = 2
        } else {
            charset = TextCharsets.forFile(file)
            skip = 0
        }
        if (skip > 0) input.skip(skip)
        return input.reader(charset).buffered()
    }

    fun htmlSlices(fallbackTitle: String, html: String): List<HtmlSlice> {
        val marks = Regex("(?is)<h([1-3])\\b[^>]*>(.*?)</h\\1>").findAll(html).toList()
        if (marks.isEmpty()) return listOf(HtmlSlice(fallbackTitle, html))
        val out = mutableListOf<HtmlSlice>()
        val preamble = html.substring(0, marks.first().range.first).trim()
        if (htmlToText(preamble).isNotBlank()) out += HtmlSlice(fallbackTitle, preamble)
        marks.forEachIndexed { index, found ->
            val end = marks.getOrNull(index + 1)?.range?.first ?: html.length
            val title = htmlToText(found.groupValues[2]).ifBlank { "$fallbackTitle ${index + 1}" }
            out += HtmlSlice(title, html.substring(found.range.first, end))
        }
        return out.ifEmpty { listOf(HtmlSlice(fallbackTitle, html)) }
    }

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
        ChapterSplit.splitMarkup(slice.title, slice.html).flatMap { piece ->
            val text = htmlToText(piece.html).trim()
            if (text.length <= ChapterSplit.MAX_CHARS) {
                listOf(EpubChapter(piece.title, xhtmlDocument(piece.title, piece.html), text))
            } else {
                chaptersFromPlain(piece.title, text)
            }
        }
    }
