// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import java.awt.image.BufferedImage

internal fun zipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, bytes) in entries) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

internal fun pngBytes(): ByteArray {
    val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
    val out = ByteArrayOutputStream()
    ImageIO.write(image, "png", out)
    return out.toByteArray()
}

internal fun jpegBytes(): ByteArray {
    val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
    val out = ByteArrayOutputStream()
    ImageIO.write(image, "jpg", out)
    return out.toByteArray()
}

internal fun epubWithChapter(text: String, fixedLayout: Boolean = false, encryptionXml: String? = null): ByteArray {
    val chapter = EpubChapter("Chapter", xhtmlDocument("Chapter", "<p>${xmlEscape(text)}</p>"), text)
    val written = EpubPackage.write(EpubSpec("Sample", listOf("Ada"), listOf(chapter), fixedLayout))
    if (encryptionXml == null) return written
    val extra = mutableListOf<Pair<String, ByteArray>>()
    java.util.zip.ZipFile(java.io.File.createTempFile("epub", ".epub").apply { writeBytes(written) }).use { zip ->
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            extra += entry.name to zip.getInputStream(entry).use { it.readBytes() }
        }
    }
    extra += "META-INF/encryption.xml" to encryptionXml.toByteArray()
    return zipBytes(extra)
}

internal fun mobiBytes(
    title: String,
    text: ByteArray,
    compression: Int = 1,
    encryption: Int = 0,
    mobiType: Int = 2,
    textLength: Int = text.size,
    extraRecords: List<ByteArray> = emptyList(),
): ByteArray {
    val record0 = ByteArray(16 + 116)
    put16(record0, 0, compression)
    put32(record0, 4, textLength)
    put16(record0, 8, 1)
    put16(record0, 10, 4096)
    put16(record0, 12, encryption)
    "MOBI".toByteArray().copyInto(record0, 16)
    put32(record0, 20, 116)
    put32(record0, 24, mobiType)
    put32(record0, 28, 65001)
    val name = ByteArray(32)
    title.toByteArray().copyInto(name, endIndex = minOf(31, title.toByteArray().size))
    val pieces = listOf(record0, text) + extraRecords
    val count = pieces.size
    val recordList = 78
    val offsets = IntArray(count)
    var cursor = recordList + count * 8
    pieces.forEachIndexed { index, bytes ->
        offsets[index] = cursor
        cursor += bytes.size
    }
    val out = ByteArray(cursor)
    name.copyInto(out)
    "BOOK".toByteArray().copyInto(out, 60)
    "MOBI".toByteArray().copyInto(out, 64)
    put16(out, 76, count)
    offsets.forEachIndexed { index, at -> put32(out, recordList + index * 8, at) }
    pieces.forEachIndexed { index, bytes -> bytes.copyInto(out, offsets[index]) }
    return out
}

private fun put16(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = (value shr 8).toByte()
    bytes[offset + 1] = value.toByte()
}

private fun put32(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = (value shr 24).toByte()
    bytes[offset + 1] = (value shr 16).toByte()
    bytes[offset + 2] = (value shr 8).toByte()
    bytes[offset + 3] = value.toByte()
}

/** A RAR4 archive with one stored file. No password flag is set. */
internal fun storedRar(name: String, data: ByteArray): ByteArray {
    val nameBytes = name.toByteArray(Charsets.US_ASCII)
    val archive = ByteArray(13)
    archive[2] = 0x73
    archive[5] = 13
    writeHeadCrc(archive)

    val header = ByteArray(32 + nameBytes.size)
    header[2] = 0x74
    header[5] = (header.size and 0xff).toByte()
    header[6] = ((header.size shr 8) and 0xff).toByte()
    put32le(header, 7, data.size)
    put32le(header, 11, data.size)
    put32le(header, 16, crc32(data))
    header[24] = 20
    header[25] = 0x30
    header[26] = (nameBytes.size and 0xff).toByte()
    header[27] = ((nameBytes.size shr 8) and 0xff).toByte()
    nameBytes.copyInto(header, 32)
    writeHeadCrc(header)

    val end = ByteArray(7)
    end[2] = 0x7B
    end[5] = 7
    writeHeadCrc(end)
    val sig = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    return sig + archive + header + data + end
}

private fun put32le(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = value.toByte()
    bytes[offset + 1] = (value shr 8).toByte()
    bytes[offset + 2] = (value shr 16).toByte()
    bytes[offset + 3] = (value shr 24).toByte()
}

private fun crc32(data: ByteArray): Int {
    val crc = java.util.zip.CRC32()
    crc.update(data)
    return crc.value.toInt()
}

private fun writeHeadCrc(header: ByteArray) {
    val crc = crc32(header.copyOfRange(2, header.size)) and 0xffff
    header[0] = crc.toByte()
    header[1] = (crc shr 8).toByte()
}

internal fun rar5Block(type: Int, flags: Int = 0): ByteArray {
    val body = byteArrayOf(type.toByte(), flags.toByte())
    val out = ByteArrayOutputStream()
    out.write(byteArrayOf(0, 0, 0, 0))
    out.write(body.size)
    out.write(body)
    return out.toByteArray()
}

internal fun utf16Le(word: String): ByteArray = word.toByteArray(Charset.forName("UTF-16LE"))
