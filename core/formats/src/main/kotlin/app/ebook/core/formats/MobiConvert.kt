// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import java.io.File
import java.nio.charset.Charset

/**
 * DRM-free Mobipocket / AZW3 / KF8 reader.
 *
 * The container layout follows the published PalmDOC and MOBI descriptions
 * (record 0 encryption field: 0 none, 1 legacy Mobipocket, 2 Mobipocket/Kindle).
 * Non-zero encryption is refused. There is no decryption step and no PID entry.
 * HUFF/CDIC (compression 17480) is not decoded; the bytes are not rewritten.
 */
internal object MobiConvert {
    fun convert(file: File): ImportResult {
        val bytes = file.readBytes()
        if (bytes.size < 78) return ImportResult.Rejected("That file is not a Kindle book.", drm = false)
        val records = palmRecords(bytes) ?: return ImportResult.Rejected("That file is not a Kindle book.", drm = false)
        if (records.isEmpty()) return ImportResult.Rejected("That Kindle book has no text records.", drm = false)
        val header = readHeader(records[0]) ?: return ImportResult.Rejected("That Kindle book has no readable header.", drm = false)
        if (header.encryption != 0 || header.drmOffset) {
            return ImportResult.Rejected(Messages.kindleDrm, drm = true)
        }
        if (header.compression == 17480) {
            return decodeHuff(file)
        }
        if (header.kf8Record != null || header.mobiType == 248) {
            fromLibmobi(file)?.let { return it }
        }
        if (header.compression != 1 && header.compression != 2) {
            return ImportResult.Rejected("That Kindle book uses an unsupported compression (${header.compression}).", drm = false)
        }
        val section = if (header.kf8Record != null && header.kf8Record in records.indices) {
            val kf8 = readHeader(records[header.kf8Record]) ?: header
            if (kf8.encryption != 0 || kf8.drmOffset) return ImportResult.Rejected(Messages.kindleDrm, drm = true)
            if (kf8.compression == 17480) return decodeHuff(file)
            kf8 to header.kf8Record
        } else {
            header to 0
        }
        val (used, recordIndex) = section
        val text = decodeText(records, used, if (recordIndex == 0) 1 else recordIndex + 1)
        val images = imageBinaries(records, firstImage = if (recordIndex == 0) 1 + used.textRecords else recordIndex + 1 + used.textRecords)
        val (html, plain) = chapterHtml(text, images)
        val title = used.fullName.ifBlank { palmName(bytes) }.ifBlank { file.nameWithoutExtension }
        val format = if (used.mobiType == 248 || header.kf8Record != null) BookFormat.AZW3 else BookFormat.MOBI
        val authors = used.authors
        val chapters = boundedKindleChapters(title, html, plain, images)
        val epub = EpubPackage.write(EpubSpec(title, authors, chapters))
        return ImportResult.Ok(
            ImportedDocument(
                format = format,
                title = title,
                authors = authors,
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = plain,
                epubBytes = epub,
            ),
        )
    }

    /** libmobi reconstructs KF8. A missing native library falls through to the PalmDOC text records. */
    private fun fromLibmobi(file: File): ImportResult? {
        val decoder = KindleCodecs.huff ?: return null
        return when (val decoded = decoder(file)) {
            NativeBook.Encrypted -> ImportResult.Rejected(Messages.kindleDrm, drm = true)
            is NativeBook.Failed ->
                if (decoded.message.contains("not loaded", ignoreCase = true)) null
                else ImportResult.Rejected(decoded.message, drm = false)
            is NativeBook.Text -> {
                val records = palmRecords(file.readBytes()).orEmpty()
                val images = imageBinaries(records, 0)
                val (html, plain) = chapterHtml(decoded.body, images)
                val title = decoded.title.ifBlank { file.nameWithoutExtension }
                val chapters = boundedKindleChapters(title, html, plain, images)
                ImportResult.Ok(document(BookFormat.AZW3, title, decoded.authors, plain, chapters))
            }
        }
    }

    internal fun boundedKindleChapters(
        title: String,
        html: String,
        plain: String,
        images: List<EpubBinary>,
    ): List<EpubChapter> {
        if (plain.length <= ChapterSplit.MAX_CHARS) {
            return listOf(EpubChapter(title, xhtmlDocument(title, html), plain, images))
        }
        val tags = images.joinToString("") { "<p><img src=\"${it.href}\" alt=\"\"/></p>" }
        return chaptersFromPlain(title, plain).map { chapter ->
            val xhtml = if (tags.isEmpty()) chapter.xhtml else chapter.xhtml.replace("</body>", "$tags</body>")
            chapter.copy(xhtml = xhtml, images = images)
        }
    }

    private fun imageBinaries(records: List<ByteArray>, firstImage: Int): List<EpubBinary> {
        if (firstImage > records.lastIndex) return emptyList()
        val out = mutableListOf<EpubBinary>()
        for (index in firstImage..records.lastIndex) {
            val rec = records[index]
            val kind = when {
                rec.size >= 3 && rec[0] == 0xFF.toByte() && rec[1] == 0xD8.toByte() && rec[2] == 0xFF.toByte() -> "jpg" to "image/jpeg"
                rec.size >= 8 && rec[0] == 0x89.toByte() && rec[1] == 'P'.code.toByte() -> "png" to "image/png"
                rec.size >= 6 && rec[0] == 'G'.code.toByte() && rec[1] == 'I'.code.toByte() && rec[2] == 'F'.code.toByte() -> "gif" to "image/gif"
                else -> null
            } ?: continue
            val n = out.size + 1
            out += EpubBinary("images/image-$n.${kind.first}", kind.second, rec)
        }
        return out
    }

    private fun chapterHtml(raw: String, images: List<EpubBinary>): Pair<String, String> {
        val plain = reflowWrappedLines(if (raw.contains('<')) htmlToText(raw) else raw.trim())
        var html = paragraphsToHtml(plain)
        images.forEachIndexed { index, image ->
            val rec = (index + 1).toString()
            html = html.replace(Regex("(?i)recindex\\s*=\\s*\"0*$rec\""), "src=\"${image.href}\"")
        }
        if (images.isNotEmpty() && !html.contains("<img", ignoreCase = true)) {
            html += images.joinToString("") { "<p><img src=\"${it.href}\" alt=\"\"/></p>" }
        }
        return html to plain
    }

    private fun decodeHuff(file: File): ImportResult {
        val decoder = KindleCodecs.huff
            ?: return ImportResult.Rejected(Messages.huff, drm = false)
        return when (val decoded = decoder(file)) {
            NativeBook.Encrypted -> ImportResult.Rejected(Messages.kindleDrm, drm = true)
            is NativeBook.Failed -> ImportResult.Rejected(decoded.message, drm = false)
            is NativeBook.Text -> {
                val title = decoded.title.ifBlank { file.nameWithoutExtension }
                val (html, plain) = markupChapter(decoded.body)
                val chapters = boundedKindleChapters(title, html, plain, emptyList())
                ImportResult.Ok(document(BookFormat.AZW3, title, decoded.authors, plain, chapters))
            }
        }
    }

    internal fun decompressPalmDoc(data: ByteArray): ByteArray {
        val out = ArrayList<Byte>(data.size * 2)
        var i = 0
        while (i < data.size) {
            val c = data[i].toInt() and 0xFF
            i++
            when {
                c in 0x01..0x08 -> {
                    val n = minOf(c, data.size - i)
                    for (k in 0 until n) out += data[i + k]
                    i += n
                }
                c == 0x00 || c in 0x09..0x7F -> out += c.toByte()
                c in 0x80..0xBF -> {
                    if (i >= data.size) break
                    val next = data[i].toInt() and 0xFF
                    i++
                    val pair = ((c and 0x3F) shl 8) or next
                    val distance = pair shr 3
                    val length = (pair and 0x07) + 3
                    if (distance <= 0 || distance > out.size) continue
                    repeat(length) { out += out[out.size - distance] }
                }
                else -> {
                    out += ' '.code.toByte()
                    out += (c xor 0x80).toByte()
                }
            }
        }
        return out.toByteArray()
    }

    private fun decodeText(records: List<ByteArray>, header: MobiHeader, firstText: Int): String {
        val raw = ByteArrayOutput()
        val last = (firstText + header.textRecords - 1).coerceAtMost(records.lastIndex)
        for (index in firstText..last) {
            if (index !in records.indices) break
            var record = records[index]
            if (header.extraFlags != 0) record = stripTrailing(record, header.extraFlags)
            val chunk = if (header.compression == 2) decompressPalmDoc(record) else record
            raw.write(chunk)
        }
        val trimmed = if (header.textLength in 1 until raw.size()) raw.toByteArray().copyOf(header.textLength) else raw.toByteArray()
        val charset = if (header.encoding == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")
        return String(trimmed, charset).trim('\u0000')
    }

    private fun stripTrailing(record: ByteArray, flags: Int): ByteArray {
        var end = record.size
        for (bit in 15 downTo 1) {
            if (flags and (1 shl bit) == 0) continue
            val (size, _) = readBackwardVarint(record, end)
            if (size <= 0 || size > end) break
            end -= size
        }
        if (flags and 1 != 0 && end > 0) {
            val n = record[end - 1].toInt() and 0x03
            end = (end - (n + 1)).coerceAtLeast(0)
        }
        return if (end == record.size) record else record.copyOf(end)
    }

    private fun readBackwardVarint(data: ByteArray, end: Int): Pair<Int, Int> {
        var i = end - 1
        var value = 0
        var shift = 0
        var consumed = 0
        while (i >= 0 && shift <= 21) {
            val b = data[i].toInt() and 0xFF
            value = value or ((b and 0x7F) shl shift)
            shift += 7
            consumed++
            i--
            if (b and 0x80 != 0) break
        }
        return value to consumed
    }

    private fun readHeader(record: ByteArray): MobiHeader? {
        if (record.size < 16) return null
        val compression = u16(record, 0)
        val textLength = u32(record, 4)
        val textRecords = u16(record, 8)
        val encryption = if (record.size >= 14) u16(record, 12) else 0
        val mobi = record.size >= 20 && String(record, 16, 4, Charsets.US_ASCII) == "MOBI"
        if (!mobi) {
            return MobiHeader(compression, textLength, textRecords, 0, 2, 1252, "", emptyList(), null, false, 0)
        }
        val headerLength = u32(record, 20)
        val mobiType = if (record.size >= 28) u32(record, 24) else 2
        val encoding = if (record.size >= 32) u32(record, 28) else 1252
        val fullName = if (record.size >= 92) {
            val offset = u32(record, 84)
            val length = u32(record, 88)
            if (offset > 0 && length > 0 && offset + length <= record.size) {
                String(record, offset, length, Charsets.UTF_8).trim('\u0000', ' ')
            } else {
                ""
            }
        } else {
            ""
        }
        val exthFlags = if (16 + headerLength > 132 && record.size >= 132) u32(record, 128) else 0
        val extraFlags = if (headerLength >= 0xE4 && record.size >= 0xF4) u32(record, 0xF0) else 0
        val drmOffset = if (16 + headerLength > 172 && record.size >= 172) {
            val offset = u32(record, 168)
            offset != 0 && offset != -1
        } else {
            false
        }
        var authors = emptyList<String>()
        var kf8: Int? = null
        if (exthFlags and 0x40 != 0) {
            val exthAt = 16 + headerLength
            if (exthAt + 12 <= record.size && String(record, exthAt, 4, Charsets.US_ASCII) == "EXTH") {
                val count = u32(record, exthAt + 8)
                var p = exthAt + 12
                var seen = 0
                while (seen < count && p + 8 <= record.size) {
                    val type = u32(record, p)
                    val length = u32(record, p + 4)
                    if (length < 8 || p + length > record.size) break
                    val data = record.copyOfRange(p + 8, p + length)
                    when (type) {
                        100 -> authors = authors + String(data, Charsets.UTF_8).trim('\u0000')
                        121 -> if (data.size >= 4) kf8 = u32(data, 0)
                    }
                    p += length
                    seen++
                }
            }
        }
        return MobiHeader(
            compression, textLength, textRecords, encryption, mobiType, encoding,
            fullName, authors.filter { it.isNotBlank() }, kf8, drmOffset, extraFlags,
        )
    }

    private fun palmRecords(bytes: ByteArray): List<ByteArray>? {
        if (bytes.size < 78) return null
        val type = String(bytes, 60, 4, Charsets.US_ASCII)
        val creator = String(bytes, 64, 4, Charsets.US_ASCII)
        val mobi = type == "BOOK" && creator == "MOBI"
        val palmdoc = type == "TEXt" && creator == "REAd"
        if (!mobi && !palmdoc) return null
        val count = u16(bytes, 76)
        if (count <= 0 || 78 + count * 8 > bytes.size) return null
        val offsets = IntArray(count) { index -> u32(bytes, 78 + index * 8) }
        return List(count) { index ->
            val start = offsets[index]
            val end = if (index + 1 < count) offsets[index + 1] else bytes.size
            if (start < 0 || end > bytes.size || end < start) ByteArray(0) else bytes.copyOfRange(start, end)
        }
    }

    private fun palmName(bytes: ByteArray): String {
        val end = bytes.take(32).indexOf(0).let { if (it < 0) 32 else it }
        return String(bytes, 0, end, Charsets.UTF_8).trim()
    }

    private fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset + 1 >= bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun u32(bytes: ByteArray, offset: Int): Int {
        if (offset + 3 >= bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private data class MobiHeader(
        val compression: Int,
        val textLength: Int,
        val textRecords: Int,
        val encryption: Int,
        val mobiType: Int,
        val encoding: Int,
        val fullName: String,
        val authors: List<String>,
        val kf8Record: Int?,
        val drmOffset: Boolean,
        val extraFlags: Int,
    )
}

private class ByteArrayOutput {
    private var buf = ByteArray(256)
    private var len = 0
    fun write(bytes: ByteArray) {
        if (len + bytes.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + bytes.size))
        bytes.copyInto(buf, len)
        len += bytes.size
    }
    fun size() = len
    fun toByteArray() = buf.copyOf(len)
}

private fun markupChapter(raw: String): Pair<String, String> {
    val text = reflowWrappedLines(if (raw.contains('<')) htmlToText(raw) else raw.trim())
    val html = paragraphsToHtml(text)
    return html to text
}
