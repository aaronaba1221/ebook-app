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
    val count = 2
    val recordList = 78
    val record0At = recordList + count * 8
    val record1At = record0At + record0.size
    val out = ByteArray(record1At + text.size)
    name.copyInto(out)
    "BOOK".toByteArray().copyInto(out, 60)
    "MOBI".toByteArray().copyInto(out, 64)
    put16(out, 76, count)
    put32(out, recordList, record0At)
    put32(out, recordList + 8, record1At)
    record0.copyInto(out, record0At)
    text.copyInto(out, record1At)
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

internal fun rar5Block(type: Int, flags: Int = 0): ByteArray {
    val body = byteArrayOf(type.toByte(), flags.toByte())
    val out = ByteArrayOutputStream()
    out.write(byteArrayOf(0, 0, 0, 0))
    out.write(body.size)
    out.write(body)
    return out.toByteArray()
}

internal fun utf16Le(word: String): ByteArray = word.toByteArray(Charset.forName("UTF-16LE"))
