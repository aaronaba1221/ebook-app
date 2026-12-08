// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.util.Locale
import java.util.zip.Inflater
import kotlin.math.hypot
import kotlin.math.max

/**
 * Word boxes from a PDF content stream. The free flavor has no Pdfium, and the
 * framework glyph matrix on API 35 reports a baseline about 28pt above the
 * text matrix, so a tap lands several lines below the word. This reads Tj/TJ
 * and maps them with the font ascent and the page's real CropBox.
 *
 * MediaBox and CropBox are not the same rectangle. A crop that does not start
 * at the media origin shifts every line by a constant amount.
 */
object PdfContentText {
    data class Extract(
        val layout: PageLayout,
        val media: String,
        val crop: String,
        val pageHeight: Float,
    )

    /** MediaBox and CropBox for the page-tap log. Does not decode the content stream. */
    fun geometry(pdf: ByteArray, pageIndex: Int): Pair<String, String>? {
        if (pageIndex < 0 || pdf.isEmpty()) return null
        val objects = scanObjects(pdf.toString(Charsets.ISO_8859_1))
        val page = objects[pageIds(objects).getOrNull(pageIndex) ?: return null] ?: return null
        val media = boxOf(page.body, "MediaBox") ?: inheritedBox(objects, page.body, "MediaBox") ?: return null
        val crop = boxOf(page.body, "CropBox") ?: inheritedBox(objects, page.body, "CropBox") ?: media
        return formatBox(media) to formatBox(crop)
    }

    fun layout(pdf: ByteArray, pageIndex: Int): Extract? {
        if (pageIndex < 0 || pdf.isEmpty()) return null
        val text = pdf.toString(Charsets.ISO_8859_1)
        val objects = scanObjects(text)
        val pageId = pageIds(objects).getOrNull(pageIndex) ?: return null
        val page = objects[pageId] ?: return null
        val media = boxOf(page.body, "MediaBox") ?: inheritedBox(objects, page.body, "MediaBox") ?: return null
        val crop = boxOf(page.body, "CropBox") ?: inheritedBox(objects, page.body, "CropBox") ?: media
        val rotate = rotateOf(page.body) ?: inheritedRotate(objects, page.body) ?: 0
        val streams = contentIds(page.body).mapNotNull { id -> objects[id]?.stream() }
        if (streams.isEmpty()) return null
        val content = streams.joinToString("\n")
        val words = placeWords(content)
        if (words.isEmpty()) return null
        val layout = assemble(words, media, crop, rotate)
        if (layout.words.isEmpty()) return null
        val height = displayedHeight(crop, rotate)
        return Extract(layout, formatBox(media), formatBox(crop), height)
    }

    /**
     * A glyph rectangle in PDF user space (origin at the bottom left) mapped onto
     * the page image. [crop] is llx, lly, urx, ury. [rotate] is the page /Rotate.
     */
    fun mapBox(
        left: Float,
        bottom: Float,
        right: Float,
        top: Float,
        crop: FloatArray,
        rotate: Int,
    ): PageSpan? {
        if (crop.size < 4) return null
        val llx = crop[0]
        val lly = crop[1]
        val urx = crop[2]
        val ury = crop[3]
        val cropW = urx - llx
        val cropH = ury - lly
        if (cropW == 0f || cropH == 0f) return null
        val corners = arrayOf(
            left to top,
            right to top,
            left to bottom,
            right to bottom,
        )
        val mapped = corners.map { (x, y) -> viewPoint(x - llx, y - lly, cropW, cropH, rotate) }
        val pageW = if (rotate % 180 == 0) cropW else cropH
        val pageH = if (rotate % 180 == 0) cropH else cropW
        if (pageW == 0f || pageH == 0f) return null
        val xs = mapped.map { it.first }
        val ys = mapped.map { it.second }
        val span = PageSpan(
            start = 0,
            end = 0,
            left = (xs.min() / pageW).coerceIn(0f, 1f),
            top = (ys.min() / pageH).coerceIn(0f, 1f),
            right = (xs.max() / pageW).coerceIn(0f, 1f),
            bottom = (ys.max() / pageH).coerceIn(0f, 1f),
        )
        if (span.right <= span.left || span.bottom <= span.top) return null
        return span
    }

    private fun viewPoint(rx: Float, ry: Float, cropW: Float, cropH: Float, rotate: Int): Pair<Float, Float> {
        val turns = ((rotate % 360) + 360) % 360
        val (vx, vyUp) = when (turns) {
            90 -> ry to (cropW - rx)
            180 -> (cropW - rx) to (cropH - ry)
            270 -> (cropH - ry) to rx
            else -> rx to ry
        }
        val pageH = if (turns % 180 == 0) cropH else cropW
        return vx to (pageH - vyUp)
    }

    private data class Obj(val body: String, val streamStart: Int, val streamLength: Int, val source: String)

    private fun Obj.stream(): String? {
        if (streamStart < 0) return null
        val raw = if (streamLength > 0 && streamStart + streamLength <= source.length) {
            source.substring(streamStart, streamStart + streamLength)
        } else {
            val end = source.indexOf("endstream", streamStart)
            if (end < 0) return null
            source.substring(streamStart, end).trim('\r', '\n')
        }
        return runCatching { decodeFilters(body, raw) }.getOrNull()
    }

    private fun scanObjects(text: String): Map<Int, Obj> {
        val out = HashMap<Int, Obj>()
        var cursor = 0
        while (cursor < text.length) {
            val match = OBJ.find(text, cursor) ?: break
            val id = match.groupValues[1].toInt()
            val start = match.range.last + 1
            val streamAt = text.indexOf("stream", start)
            val endobj = text.indexOf("endobj", start)
            if (endobj < 0) break
            val headerEnd = if (streamAt in start until endobj) streamAt else endobj
            val body = text.substring(start, headerEnd)
            if (streamAt in start until endobj) {
                var data = streamAt + "stream".length
                if (data < text.length && text[data] == '\r') data++
                if (data < text.length && text[data] == '\n') data++
                val length = LENGTH.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                out[id] = Obj(body, data, length, text)
            } else {
                out[id] = Obj(body, -1, -1, text)
            }
            cursor = endobj + "endobj".length
        }
        return out
    }

    private fun pageIds(objects: Map<Int, Obj>): List<Int> {
        val pages = objects.entries.firstOrNull { it.value.body.contains("/Type /Pages") }?.key
        if (pages != null) {
            val walked = ArrayList<Int>()
            val seen = HashSet<Int>()
            fun walk(id: Int) {
                if (!seen.add(id)) return
                val body = objects[id]?.body ?: return
                if (body.contains("/Type /Page") && !body.contains("/Type /Pages")) {
                    walked += id
                    return
                }
                for (kid in refs(body, "Kids")) walk(kid)
            }
            walk(pages)
            if (walked.isNotEmpty()) return walked
        }
        return objects.entries
            .filter { it.value.body.contains("/Type /Page") && !it.value.body.contains("/Type /Pages") }
            .map { it.key }
            .sorted()
    }

    private fun refs(body: String, key: String): List<Int> {
        val array = Regex("/$key\\s*\\[([^\\]]+)]").find(body)?.groupValues?.get(1)
        val source = array ?: return Regex("/$key\\s+(\\d+)\\s+0\\s+R").find(body)?.let {
            listOf(it.groupValues[1].toInt())
        } ?: emptyList()
        return REF.findAll(source).map { it.groupValues[1].toInt() }.toList()
    }

    private fun contentIds(body: String): List<Int> = refs(body, "Contents")

    private fun boxOf(body: String, name: String): FloatArray? {
        val found = Regex("/$name\\s*\\[\\s*([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s*]").find(body)
            ?: return null
        return FloatArray(4) { found.groupValues[it + 1].toFloat() }
    }

    private fun inheritedBox(objects: Map<Int, Obj>, body: String, name: String): FloatArray? {
        val parent = Regex("/Parent\\s+(\\d+)\\s+0\\s+R").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val parentBody = objects[parent]?.body ?: return null
        return boxOf(parentBody, name) ?: inheritedBox(objects, parentBody, name)
    }

    private fun rotateOf(body: String): Int? =
        Regex("/Rotate\\s+(-?\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull()

    private fun inheritedRotate(objects: Map<Int, Obj>, body: String): Int? {
        val parent = Regex("/Parent\\s+(\\d+)\\s+0\\s+R").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val parentBody = objects[parent]?.body ?: return null
        return rotateOf(parentBody) ?: inheritedRotate(objects, parentBody)
    }

    private fun formatBox(box: FloatArray): String =
        box.joinToString(",") { value ->
            if (value == value.toLong().toFloat()) value.toLong().toString()
            else String.format(Locale.US, "%.4f", value).trimEnd('0')
        }

    private fun displayedHeight(crop: FloatArray, rotate: Int): Float {
        val height = crop[3] - crop[1]
        val width = crop[2] - crop[0]
        return if (rotate % 180 == 0) height else width
    }

    private data class Glyph(
        val text: String,
        val x: Float,
        val baseline: Float,
        val width: Float,
        val size: Float,
    )

    private fun placeWords(content: String): List<Glyph> {
        val tokens = tokenize(content)
        val stack = ArrayDeque<FloatArray>()
        var ctm = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        var tm = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        var tlm = tm.copyOf()
        var leading = 0f
        var size = 10f
        var charSpace = 0f
        var wordSpace = 0f
        var inText = false
        val words = ArrayList<Glyph>()
        var index = 0
        val nums = ArrayList<Float>()
        fun take(): FloatArray = nums.toFloatArray().also { nums.clear() }
        fun user(matrix: FloatArray): Pair<Float, Float> {
            val x = ctm[0] * matrix[4] + ctm[2] * matrix[5] + ctm[4]
            val y = ctm[1] * matrix[4] + ctm[3] * matrix[5] + ctm[5]
            return x to y
        }
        fun show(raw: String) {
            if (!inText || raw.isEmpty()) return
            var pending = ""
            var pendingStart = tm.copyOf()
            fun flush() {
                if (pending.isEmpty()) return
                val (x0, y0) = user(pendingStart)
                val (x1, y1) = user(tm)
                words += Glyph(pending, x0, y0, hypot(x1 - x0, y1 - y0), size)
                pending = ""
            }
            for (ch in raw) {
                val advance = advanceOf(ch, size, charSpace, wordSpace)
                if (ch.isWhitespace()) {
                    flush()
                    tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, advance, 0f))
                    pendingStart = tm.copyOf()
                } else {
                    if (pending.isEmpty()) pendingStart = tm.copyOf()
                    pending += ch
                    tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, advance, 0f))
                }
            }
            flush()
        }
        while (index < tokens.size) {
            val token = tokens[index]
            val number = token.toFloatOrNull()
            if (number != null) {
                nums += number
                index++
                continue
            }
            if (token.startsWith("(")) {
                val text = token.substring(1)
                val op = tokens.getOrNull(index + 1)
                when (op) {
                    "Tj" -> {
                        show(text)
                        index += 2
                        nums.clear()
                        continue
                    }
                    "'" -> {
                        tlm = multiply(floatArrayOf(1f, 0f, 0f, 1f, 0f, -leading), tlm)
                        tm = tlm.copyOf()
                        show(text)
                        index += 2
                        nums.clear()
                        continue
                    }
                    "\"" -> {
                        val n = take()
                        if (n.size >= 2) {
                            wordSpace = n[n.size - 2]
                            charSpace = n[n.size - 1]
                        }
                        tlm = multiply(floatArrayOf(1f, 0f, 0f, 1f, 0f, -leading), tlm)
                        tm = tlm.copyOf()
                        show(text)
                        index += 2
                        continue
                    }
                }
                index++
                nums.clear()
                continue
            }
            when (token) {
                "q" -> stack.addLast(ctm.copyOf())
                "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                "cm" -> {
                    val n = take()
                    if (n.size >= 6) ctm = multiply(ctm, n.copyOfRange(n.size - 6, n.size))
                }
                "BT" -> {
                    inText = true
                    tm = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
                    tlm = tm.copyOf()
                    nums.clear()
                }
                "ET" -> {
                    inText = false
                    nums.clear()
                }
                "Tm" -> {
                    val n = take()
                    if (n.size >= 6) {
                        tm = n.copyOfRange(n.size - 6, n.size)
                        tlm = tm.copyOf()
                    }
                }
                "Td", "TD" -> {
                    val n = take()
                    if (n.size >= 2) {
                        val tx = n[n.size - 2]
                        val ty = n[n.size - 1]
                        if (token == "TD") leading = -ty
                        tlm = multiply(floatArrayOf(1f, 0f, 0f, 1f, tx, ty), tlm)
                        tm = tlm.copyOf()
                    }
                }
                "TL" -> {
                    val n = take()
                    if (n.isNotEmpty()) leading = n.last()
                }
                "Tf" -> {
                    val n = take()
                    if (n.isNotEmpty()) size = n.last().coerceAtLeast(0.1f)
                }
                "Tc" -> {
                    val n = take()
                    if (n.isNotEmpty()) charSpace = n.last()
                }
                "Tw" -> {
                    val n = take()
                    if (n.isNotEmpty()) wordSpace = n.last()
                }
                "T*" -> {
                    nums.clear()
                    tlm = multiply(floatArrayOf(1f, 0f, 0f, 1f, 0f, -leading), tlm)
                    tm = tlm.copyOf()
                }
                "TJ" -> {
                    // Numbers were kept; strings were separate tokens. Handled below when '[' is seen.
                    nums.clear()
                }
                "[" -> {
                    index++
                    val parts = ArrayList<String>()
                    while (index < tokens.size && tokens[index] != "]") {
                        parts += tokens[index]
                        index++
                    }
                    val showNext = tokens.getOrNull(index + 1) == "TJ"
                    if (showNext && inText) {
                        var adjust = 0f
                        for (part in parts) {
                            val n = part.toFloatOrNull()
                            if (n != null) {
                                adjust += n
                            } else if (part.startsWith("(")) {
                                if (adjust != 0f) {
                                    tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, -adjust / 1000f * size, 0f))
                                    adjust = 0f
                                }
                                show(part.substring(1))
                            }
                        }
                        if (adjust != 0f) {
                            tm = multiply(tm, floatArrayOf(1f, 0f, 0f, 1f, -adjust / 1000f * size, 0f))
                        }
                    }
                    nums.clear()
                }
                else -> nums.clear()
            }
            index++
        }
        return words
    }

    private fun advanceOf(ch: Char, size: Float, charSpace: Float, wordSpace: Float): Float {
        val code = ch.code
        val units = if (code in widths.indices) widths[code] else 500
        val extra = if (ch == ' ') wordSpace else 0f
        return units / 1000f * size + charSpace + extra
    }

    private fun assemble(words: List<Glyph>, media: FloatArray, crop: FloatArray, rotate: Int): PageLayout {
        val ordered = words.sortedWith(compareByDescending<Glyph> { it.baseline }.thenBy { it.x })
        val lines = ArrayList<MutableList<Glyph>>()
        for (word in ordered) {
            val line = lines.lastOrNull()
            val anchor = line?.firstOrNull()
            val slop = (anchor?.size ?: word.size) * 0.45f
            if (line == null || anchor == null || kotlin.math.abs(word.baseline - anchor.baseline) > slop) {
                lines += mutableListOf(word)
            } else {
                line += word
            }
        }
        lines.forEach { line -> line.sortBy { it.x } }
        val split = ArrayList<List<Glyph>>()
        val pageW = max(media[2] - media[0], 1f)
        for (line in lines) {
            var group = ArrayList<Glyph>()
            for (word in line) {
                val previous = group.lastOrNull()
                if (previous != null && word.x - (previous.x + previous.width) > pageW * 0.18f) {
                    split += group
                    group = ArrayList()
                }
                group += word
            }
            if (group.isNotEmpty()) split += group
        }
        val columns = ArrayList<MutableList<List<Glyph>>>()
        for (line in split) {
            val x = line.first().x
            val column = columns.firstOrNull { column ->
                val left = column.minOf { it.first().x }
                val right = column.maxOf { it.last().x }
                x in (left - pageW * 0.18f)..(right + pageW * 0.18f)
            } ?: mutableListOf<List<Glyph>>().also { columns += it }
            column += line
        }
        // An indented title is one short line, not a second column. Two columns
        // are read left to right only when each one has several lines.
        val reading = if (columns.count { it.size >= 3 } >= 2) {
            columns.sortedBy { it.minOf { line -> line.first().x } }.flatMap { column ->
                column.sortedByDescending { line -> line.first().baseline }
            }
        } else {
            split
        }
        val text = StringBuilder()
        val placed = ArrayList<PageSpan>()
        val lineBoxes = ArrayList<PageSpan>()
        for (line in reading) {
            if (text.isNotEmpty()) text.append('\n')
            val lineStart = text.length
            val boxes = ArrayList<PageSpan>()
            line.forEachIndexed { at, word ->
                if (at > 0) text.append(' ')
                val start = text.length
                text.append(word.text)
                val ascent = word.size * 0.72f
                val descent = word.size * 0.2f
                val span = mapBox(
                    left = word.x,
                    bottom = word.baseline - descent,
                    right = word.x + word.width,
                    top = word.baseline + ascent,
                    crop = crop,
                    rotate = rotate,
                )?.copy(start = start, end = text.length) ?: return@forEachIndexed
                placed += span
                boxes += span
            }
            if (boxes.isNotEmpty()) {
                lineBoxes += PageSpan(
                    start = lineStart,
                    end = text.length,
                    left = boxes.minOf { it.left },
                    top = boxes.minOf { it.top },
                    right = boxes.maxOf { it.right },
                    bottom = boxes.maxOf { it.bottom },
                )
            }
        }
        return PageLayout(text.toString(), placed, lineBoxes)
    }

    private fun multiply(m: FloatArray, n: FloatArray): FloatArray = floatArrayOf(
        m[0] * n[0] + m[2] * n[1],
        m[1] * n[0] + m[3] * n[1],
        m[0] * n[2] + m[2] * n[3],
        m[1] * n[2] + m[3] * n[3],
        m[0] * n[4] + m[2] * n[5] + m[4],
        m[1] * n[4] + m[3] * n[5] + m[5],
    )

    private fun decodeFilters(dict: String, raw: String): String? {
        val names = FILTER.find(dict)?.groupValues?.get(1)
            ?: NAME_FILTER.find(dict)?.groupValues?.get(1)
        var bytes = raw.toByteArray(Charsets.ISO_8859_1)
        // The array is the decode order: ReportLab writes ASCII85Decode then FlateDecode.
        val filters = names?.split('/')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        for (filter in filters) {
            bytes = when (filter) {
                "FlateDecode" -> inflate(bytes) ?: return null
                "ASCII85Decode" -> ascii85(bytes.toString(Charsets.ISO_8859_1))
                "ASCIIHexDecode" -> asciiHex(bytes.toString(Charsets.ISO_8859_1))
                else -> return null
            }
        }
        return bytes.toString(Charsets.ISO_8859_1)
    }

    private fun inflate(bytes: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(bytes)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && inflater.needsInput()) break
                if (n > 0) out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun ascii85(raw: String): ByteArray {
        val clean = buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                if (i + 1 < raw.length && raw[i] == '~' && raw[i + 1] == '>') break
                if (!raw[i].isWhitespace()) append(raw[i])
                i++
            }
        }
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

    private fun asciiHex(raw: String): ByteArray {
        val clean = raw.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        val padded = if (clean.length % 2 == 0) clean else clean + "0"
        return ByteArray(padded.length / 2) { index ->
            padded.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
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
            if (c == '%') {
                while (i < content.length && content[i] != '\n') i++
                continue
            }
            if (c == '(') {
                i++
                val buf = StringBuilder()
                var depth = 1
                while (i < content.length && depth > 0) {
                    val ch = content[i]
                    if (ch == '\\' && i + 1 < content.length) {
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
                        if (n in '0'..'7') {
                            var oct = n.toString()
                            i += 2
                            repeat(2) {
                                if (i < content.length && content[i] in '0'..'7') {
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
                    if (ch == '(') depth++
                    if (ch == ')') {
                        depth--
                        if (depth == 0) {
                            i++
                            break
                        }
                    }
                    buf.append(ch)
                    i++
                }
                tokens += "(" + buf.toString()
                continue
            }
            if (c == '<' && i + 1 < content.length && content[i + 1] != '<') {
                val end = content.indexOf('>', i + 1)
                if (end < 0) break
                val hex = asciiHex(content.substring(i + 1, end))
                tokens += "(" + hex.toString(Charsets.ISO_8859_1)
                i = end + 1
                continue
            }
            if (c == '[' || c == ']') {
                tokens += c.toString()
                i++
                continue
            }
            val start = i
            while (i < content.length && !content[i].isWhitespace() && content[i] != '(' && content[i] != '[' && content[i] != ']') {
                i++
            }
            tokens += content.substring(start, i)
        }
        return tokens
    }

    private val OBJ = Regex("(\\d+)\\s+\\d+\\s+obj")
    private val LENGTH = Regex("/Length\\s+(\\d+)")
    private val REF = Regex("(\\d+)\\s+0\\s+R")
    private val FILTER = Regex("/Filter\\s*\\[([^\\]]+)]")
    private val NAME_FILTER = Regex("/Filter\\s*/([A-Za-z0-9]+)")

    /** WinAnsi Helvetica advances, in thousandths of an em. Missing codes use 500. */
    private val widths: IntArray = IntArray(256) { 500 }.also { w ->
        val basic = mapOf(
            ' ' to 278, '!' to 278, '"' to 355, '#' to 556, '$' to 556, '%' to 889, '&' to 667,
            '\'' to 191, '(' to 333, ')' to 333, '*' to 389, '+' to 584, ',' to 278, '-' to 333,
            '.' to 278, '/' to 278, ':' to 278, ';' to 278, '<' to 584, '=' to 584, '>' to 584,
            '?' to 556, '@' to 1015, '[' to 278, '\\' to 278, ']' to 278, '^' to 469, '_' to 556,
            '`' to 333,
        )
        basic.forEach { (ch, width) -> w[ch.code] = width }
        "0123456789".forEach { w[it.code] = 556 }
        val upper = intArrayOf(667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611)
        val lower = intArrayOf(556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500)
        upper.forEachIndexed { index, width -> w['A'.code + index] = width }
        lower.forEachIndexed { index, width -> w['a'.code + index] = width }
        w[0x91] = 222
        w[0x92] = 222
        w[0x93] = 333
        w[0x94] = 333
        w[0x96] = 556
        w[0x97] = 1000
        w[0xA0] = 278
    }
}
