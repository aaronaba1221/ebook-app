// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * UTF-8 when the sample is valid UTF-8. Otherwise GB18030 when the decode contains
 * a common CJK character, and windows-1251 for the remaining 8-bit text (Cyrillic).
 */
object TextCharsets {
    private val commonCjk = "的一是不了人我在有他这为之大来以个中上们到说时要就出会也子生能而着过对自那得后多小么起天去好你"

    fun decode(bytes: ByteArray): String {
        val charset = detect(bytes)
        val text = bytes.toString(charset)
        return when {
            charset == Charsets.UTF_8 && bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                text.removePrefix("\uFEFF")
            else -> text
        }
    }

    fun forFile(file: File): Charset {
        val sample = ByteArray(8192)
        val n = file.inputStream().use { it.read(sample) }
        if (n <= 0) return Charsets.UTF_8
        return detect(sample.copyOf(n))
    }

    fun detect(bytes: ByteArray): Charset {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Charsets.UTF_8
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return Charsets.UTF_16LE
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return Charsets.UTF_16BE
        if (isUtf8(bytes)) return Charsets.UTF_8
        val gb = Charset.forName("GB18030")
        val decoded = bytes.toString(gb)
        if (decoded.any { it in commonCjk }) return gb
        return Charset.forName("windows-1251")
    }

    private fun isUtf8(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return true
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: java.nio.charset.CharacterCodingException) {
            false
        }
    }
}
