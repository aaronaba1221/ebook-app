// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater

/**
 * Page count and literal text from a PDF, without a platform renderer.
 * Encrypted files are not decoded. Compressed content streams are inflated
 * only so a text page can be shown before Pdfium or PdfRenderer draws it.
 */
internal object PdfSketch {
    data class Sketch(val pageCount: Int, val text: String)

    /** Page count and the first page's point size. Does not inflate streams or read the middle of a large file. */
    data class Outline(val pageCount: Int, val widthPt: Int, val heightPt: Int)

    fun outline(file: File): Outline {
        if (!file.isFile || file.length() <= 0L) return Outline(0, 0, 0)
        if (EbookImporter.pdfEncrypted(file)) return Outline(0, 0, 0)
        val head = readAt(file, 0L, 512 * 1024)
        val tailLen = minOf(file.length(), 256 * 1024L).toInt()
        val tail = if (file.length() <= head.size) ByteArray(0) else readAt(file, file.length() - tailLen, tailLen)
        val raw = head.toString(Charsets.ISO_8859_1) + tail.toString(Charsets.ISO_8859_1)
        val box = mediaBox(raw)
        return Outline(maxOf(maxCount(raw), pageObjects(raw)), box.first, box.second)
    }

    private const val MAX_FILE = 12_000_000
    private const val MAX_STREAM = 1_000_000
    private const val MAX_INFLATED = 4_000_000

    fun read(file: File): Sketch {
        if (!file.isFile || file.length() <= 0L) return Sketch(0, "")
        if (EbookImporter.pdfEncrypted(file)) return Sketch(0, "")
        if (file.length() > MAX_FILE) return Sketch(countSample(file), "")
        val bytes = file.readBytes()
        val raw = bytes.toString(Charsets.ISO_8859_1)
        val counted = maxOf(maxCount(raw), pageObjects(raw))
        val text = StringBuilder()
        appendText(raw, text)
        var inflatedBudget = MAX_INFLATED
        for (stream in inflateStreams(bytes)) {
            if (inflatedBudget <= 0) break
            val slice = if (stream.size > inflatedBudget) stream.copyOf(inflatedBudget) else stream
            inflatedBudget -= slice.size
            appendText(slice.toString(Charsets.ISO_8859_1), text)
        }
        val spoken = text.toString().replace(Regex("[\\t ]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
        val pages = when {
            counted > 0 -> counted
            spoken.isNotEmpty() -> 1
            else -> 0
        }
        return Sketch(pages, spoken)
    }

    /** A fixed-layout PDF with no pages and no text is the blank reader. Do not keep that row. */
    fun canShow(pageFiles: Int, chapterCount: Int, speakable: String): Boolean =
        pageFiles > 0 || chapterCount > 0 || speakable.isNotBlank()

    private fun readAt(file: File, offset: Long, length: Int): ByteArray {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset.coerceAtLeast(0L))
            val buf = ByteArray(length)
            val n = raf.read(buf)
            return if (n <= 0) ByteArray(0) else buf.copyOf(n)
        }
    }

    private fun mediaBox(raw: String): Pair<Int, Int> {
        val match = Regex("/MediaBox\\s*\\[\\s*-?\\d+\\s+-?\\d+\\s+(\\d+)\\s+(\\d+)\\s*]").find(raw)
            ?: return 612 to 792
        val width = match.groupValues[1].toIntOrNull() ?: 612
        val height = match.groupValues[2].toIntOrNull() ?: 792
        return width.coerceAtLeast(1) to height.coerceAtLeast(1)
    }

    private fun countSample(file: File): Int {
        val head = file.inputStream().use { input ->
            val buf = ByteArray(512 * 1024)
            val n = input.read(buf)
            if (n <= 0) ByteArray(0) else buf.copyOf(n)
        }
        val raw = head.toString(Charsets.ISO_8859_1)
        return maxOf(maxCount(raw), pageObjects(raw))
    }

    private fun maxCount(raw: String): Int =
        Regex("/Count\\s+(\\d+)").findAll(raw).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0

    private fun pageObjects(raw: String): Int =
        Regex("/Type\\s*/Page(?!s)").findAll(raw).count()

    private fun appendText(raw: String, into: StringBuilder) {
        // A reluctant regex over a Flate image stream overflows the matcher.
        // Walk literal strings linearly and keep each one short.
        var i = 0
        while (i < raw.length) {
            val open = raw.indexOf('(', i)
            if (open < 0) break
            val close = closeLiteral(raw, open + 1)
            if (close < 0) {
                i = open + 1
                continue
            }
            var at = close + 1
            while (at < raw.length && raw[at].isWhitespace()) at++
            if (raw.startsWith("Tj", at) || raw.startsWith("TJ", at)) {
                appendPiece(into, pdfString(raw.substring(open + 1, close)))
            }
            i = close + 1
        }
    }

    private fun closeLiteral(raw: String, from: Int): Int {
        val limit = (from + 2_000).coerceAtMost(raw.length)
        var i = from
        while (i < limit) {
            when (raw[i]) {
                '\\' -> i += 2
                ')' -> return i
                else -> i++
            }
        }
        return -1
    }

    private fun appendPiece(into: StringBuilder, piece: String) {
        val cleaned = piece.replace('\u0000', ' ').trim()
        if (cleaned.isEmpty()) return
        val printable = cleaned.count { it == '\n' || it.code in 32..126 || it.code > 160 }
        if (printable.toFloat() / cleaned.length < 0.8f) return
        if (into.isNotEmpty() && !into.endsWith('\n')) into.append(' ')
        into.append(cleaned)
    }

    private fun pdfString(raw: String): String = buildString {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c != '\\') {
                append(c)
                i++
                continue
            }
            if (i + 1 >= raw.length) break
            val escape = raw[i + 1]
            i += 2
            when (escape) {
                'n' -> append('\n')
                'r' -> append('\r')
                't' -> append('\t')
                'b' -> append('\b')
                'f' -> append('\u000c')
                '(', ')', '\\' -> append(escape)
                in '0'..'7' -> {
                    val oct = StringBuilder().append(escape)
                    var extra = 0
                    while (extra < 2 && i < raw.length && raw[i] in '0'..'7') {
                        oct.append(raw[i])
                        i++
                        extra++
                    }
                    append(oct.toString().toInt(8).toChar())
                }
                '\n', '\r' -> Unit
                else -> append(escape)
            }
        }
    }

    private fun inflateStreams(bytes: ByteArray): List<ByteArray> {
        val raw = bytes.toString(Charsets.ISO_8859_1)
        val out = mutableListOf<ByteArray>()
        var from = 0
        while (from < raw.length) {
            val filter = raw.indexOf("/FlateDecode", from)
            if (filter < 0) break
            val stream = raw.indexOf("stream", filter)
            val endObj = raw.indexOf("endobj", filter)
            if (stream < 0 || (endObj in 0 until stream)) {
                from = filter + 12
                continue
            }
            var dataAt = stream + "stream".length
            if (dataAt < bytes.size && bytes[dataAt] == '\r'.code.toByte()) dataAt++
            if (dataAt < bytes.size && bytes[dataAt] == '\n'.code.toByte()) dataAt++
            val end = raw.indexOf("endstream", dataAt)
            if (end < 0) break
            val length = (end - dataAt).coerceAtMost(MAX_STREAM)
            if (length > 0) {
                val inflated = inflate(bytes.copyOfRange(dataAt, dataAt + length))
                if (inflated != null && inflated.isNotEmpty()) out += inflated
            }
            from = end + 9
        }
        return out
    }

    private fun inflate(data: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val sink = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var produced = 0
            while (!inflater.finished() && produced < MAX_STREAM) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                sink.write(buf, 0, n)
                produced += n
            }
            sink.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }
}
