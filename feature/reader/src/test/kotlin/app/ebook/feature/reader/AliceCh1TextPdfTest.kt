// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PageSpan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.zip.Inflater

/**
 * Positions from the real ReportLab file, converted the same way Pdfium's
 * character boxes are: baseline plus the font ascent, then `(pageHeight - top) / pageHeight`.
 */
class AliceCh1TextPdfTest {
    @Test fun aliceAndWhiteSitOnTheRenderedLinesAndATapHitsWhite() {
        val layout = layoutOf(loadPdf())
        val alice = layout.words.first { layout.text.substring(it.start, it.end) == "Alice" }
        val white = layout.words.first { layout.text.substring(it.start, it.end) == "White" }
        assertEquals(0.137f, alice.top, 0.005f)
        assertEquals(0.228f, white.top, 0.005f)
        assertEquals(568, layout.text.indexOf("White"))
        assertEquals(568, white.start)
        val tap = PageTap.wordStart(
            layout.words,
            (white.left + white.right) / 2f,
            (white.top + white.bottom) / 2f,
        )
        assertEquals(568, tap)
    }

    @Test fun aRightMarginTapIsNotTheNearestWord() {
        val wide = PageSpan(0, 4, 0.70f, 0.74f, 0.99f, 0.78f)
        assertNull(PageTap.wordStart(listOf(wide), 0.9625f, 0.766f))
        assertEquals(0, PageTap.wordStart(listOf(wide), 0.80f, 0.76f))
    }

    private fun loadPdf(): ByteArray {
        val loader = checkNotNull(javaClass.classLoader)
        val stream = loader.getResourceAsStream("alice-ch1-text.pdf")
            ?: error("alice-ch1-text.pdf is not on the test classpath")
        return stream.use { it.readBytes() }
    }

    private fun layoutOf(pdf: ByteArray): PageLayout {
        val runs = textLines(pdf)
        assertTrue(runs.size > 4, "decoded ${runs.size} lines")
        return PageLayout.fromLineRuns(runs)
    }

    private data class GlyphWord(val text: String, val baseline: Float, val size: Float)

    private fun textLines(pdf: ByteArray): List<Pair<String, PageSpan>> {
        val content = firstContentStream(pdf)
        val words = glyphs(content)
        val lines = words.groupBy { (it.baseline * 10f).toInt() }.toSortedMap(compareByDescending { it })
        return lines.values.map { line ->
            val text = line.joinToString(" ") { it.text }
            val size = line.first().size
            val baseline = line.first().baseline
            val ascent = size * 0.72f
            val box = PageLayout.pdfUserBox(
                left = 78f,
                right = 534f,
                bottom = baseline - size * 0.2f,
                top = baseline + ascent,
                pageWidth = 612f,
                pageHeight = 792f,
            )
            assertNotNull(box)
            text to box!!
        }
    }

    private fun glyphs(content: String): List<GlyphWord> {
        val tokens = tokenize(content)
        val stack = ArrayDeque<FloatArray>()
        var ctm = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        var tm = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        var leading = 0f
        var size = 10f
        val words = ArrayList<GlyphWord>()
        var i = 0
        val nums = ArrayList<Float>()
        fun takeNums() = nums.toFloatArray().also { nums.clear() }
        while (i < tokens.size) {
            val token = tokens[i]
            val number = token.toFloatOrNull()
            if (number != null) {
                nums += number
                i++
                continue
            }
            if (token.startsWith("(")) {
                val text = token.substring(1)
                if (i + 1 < tokens.size && tokens[i + 1] == "Tj") {
                    val ux = ctm[0] * tm[4] + ctm[2] * tm[5] + ctm[4]
                    val uy = ctm[1] * tm[4] + ctm[3] * tm[5] + ctm[5]
                    var buf = ""
                    for (ch in text) {
                        if (ch.isWhitespace()) {
                            if (buf.isNotEmpty()) {
                                words += GlyphWord(buf, uy, size)
                                buf = ""
                            }
                        } else {
                            buf += ch
                        }
                    }
                    if (buf.isNotEmpty()) words += GlyphWord(buf, uy, size)
                    i += 2
                    nums.clear()
                    continue
                }
                i++
                nums.clear()
                continue
            }
            when (token) {
                "q" -> stack.addLast(ctm.copyOf())
                "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                "cm" -> {
                    val n = takeNums()
                    if (n.size >= 6) ctm = multiply(ctm, n.copyOfRange(n.size - 6, n.size))
                }
                "Tm" -> {
                    val n = takeNums()
                    if (n.size >= 6) tm = n.copyOfRange(n.size - 6, n.size)
                }
                "Td" -> {
                    val n = takeNums()
                    if (n.size >= 2) tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, n[n.size - 2], n[n.size - 1]))
                }
                "TL" -> {
                    val n = takeNums()
                    if (n.isNotEmpty()) leading = n.last()
                }
                "Tf" -> {
                    val n = takeNums()
                    if (n.isNotEmpty()) size = n.last()
                }
                "T*" -> {
                    nums.clear()
                    tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, 0f, -leading))
                }
                else -> nums.clear()
            }
            i++
        }
        return words
    }

    private fun multiply(m: FloatArray, n: FloatArray): FloatArray = floatArrayOf(
        m[0] * n[0] + m[2] * n[1],
        m[1] * n[0] + m[3] * n[1],
        m[0] * n[2] + m[2] * n[3],
        m[1] * n[2] + m[3] * n[3],
        m[0] * n[4] + m[2] * n[5] + m[4],
        m[1] * n[4] + m[3] * n[5] + m[5],
    )

    private fun firstContentStream(pdf: ByteArray): String {
        val text = pdf.toString(Charsets.ISO_8859_1)
        val start = text.indexOf("stream\n")
        val end = text.indexOf("endstream", start)
        var raw = text.substring(start + "stream\n".length, end).trim()
        if (raw.endsWith("~>")) raw = raw.dropLast(2)
        val inflated = Inflater()
        inflated.setInput(ascii85(raw))
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflated.finished()) {
            val n = inflated.inflate(buf)
            if (n == 0 && inflated.needsInput()) break
            if (n > 0) out.write(buf, 0, n)
        }
        inflated.end()
        return out.toString(Charsets.ISO_8859_1)
    }

    private fun ascii85(raw: String): ByteArray {
        val clean = raw.filter { !it.isWhitespace() }
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < clean.length) {
            if (clean[i] == 'z') {
                out.write(ByteArray(4))
                i++
                continue
            }
            val group = CharArray(5) { 'u' }
            var n = 0
            while (n < 5 && i < clean.length) {
                group[n] = clean[i]
                n++
                i++
            }
            var value = 0L
            for (ch in group) value = value * 85 + (ch.code - 33)
            val bytes = byteArrayOf(
                (value shr 24).toByte(),
                (value shr 16).toByte(),
                (value shr 8).toByte(),
                value.toByte(),
            )
            out.write(bytes, 0, (n - 1).coerceAtLeast(0))
        }
        return out.toByteArray()
    }

    private fun tokenize(content: String): List<String> {
        val tokens = ArrayList<String>()
        var i = 0
        while (i < content.length) {
            val c = content[i]
            if (c.isWhitespace()) {
                i++
                continue
            }
            if (c == '(') {
                i++
                val buf = StringBuilder()
                while (i < content.length) {
                    if (content[i] == '\\' && i + 1 < content.length) {
                        val n = content[i + 1]
                        val mapped = when (n) {
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'b' -> '\b'
                            'f' -> '\u000c'
                            '(', ')', '\\' -> n
                            else -> null
                        }
                        if (mapped != null) {
                            buf.append(mapped)
                            i += 2
                            continue
                        }
                        if (n.isDigit()) {
                            var oct = n.toString()
                            i += 2
                            repeat(2) {
                                if (i < content.length && content[i].isDigit()) {
                                    oct += content[i]
                                    i++
                                }
                            }
                            buf.append(oct.toInt(8).toChar())
                            continue
                        }
                        buf.append(n)
                        i += 2
                        continue
                    }
                    if (content[i] == ')') {
                        i++
                        break
                    }
                    buf.append(content[i])
                    i++
                }
                tokens += "(" + buf.toString()
                continue
            }
            val start = i
            while (i < content.length && !content[i].isWhitespace() && content[i] != '(' && content[i] != ')') i++
            tokens += content.substring(start, i)
        }
        return tokens
    }
}
