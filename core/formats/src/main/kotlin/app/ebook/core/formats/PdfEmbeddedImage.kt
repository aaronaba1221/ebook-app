// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.util.zip.Inflater

/**
 * The largest DeviceGray image painted by a page.
 *
 * Framework PdfRenderer on API 35 can leave a Flate DeviceGray XObject blank
 * (ink stays 0), so OCR then has nothing to read. The pixels are still in the
 * file. This returns those bytes; it does not build a bitmap.
 */
object PdfEmbeddedImage {
    data class Gray(val width: Int, val height: Int, val pixels: ByteArray)

    fun largestGray(pdf: ByteArray): Gray? {
        if (pdf.isEmpty() || pdf.size > 20_000_000) return null
        val text = pdf.toString(Charsets.ISO_8859_1)
        var best: Gray? = null
        var from = 0
        while (from < text.length) {
            val at = text.indexOf("/Subtype", from)
            if (at < 0) break
            val windowEnd = (at + 500).coerceAtMost(text.length)
            val window = text.substring(at, windowEnd)
            from = at + 8
            if (!window.contains("/Image")) continue
            if (!window.contains("DeviceGray") || !window.contains("FlateDecode")) continue
            val width = number(window, "/Width") ?: continue
            val height = number(window, "/Height") ?: continue
            if (width <= 0 || height <= 0 || width > 8000 || height > 8000) continue
            val streamAt = text.indexOf("stream", at)
            if (streamAt < 0 || streamAt > at + 800) continue
            var dataAt = streamAt + "stream".length
            if (dataAt < pdf.size && pdf[dataAt] == '\r'.code.toByte()) dataAt++
            if (dataAt < pdf.size && pdf[dataAt] == '\n'.code.toByte()) dataAt++
            val end = text.indexOf("endstream", dataAt)
            if (end < 0) continue
            val inflated = inflate(pdf.copyOfRange(dataAt, end)) ?: continue
            val need = width * height
            if (inflated.size < need) continue
            val gray = Gray(width, height, inflated.copyOf(need))
            if (best == null || need > best.width * best.height) best = gray
            from = end + "endstream".length
        }
        return best
    }

    private fun number(window: String, key: String): Int? {
        val at = window.indexOf(key)
        if (at < 0) return null
        val tail = window.substring(at + key.length).dropWhile { it == ' ' || it == '\n' || it == '\r' }
        val digits = tail.takeWhile { it.isDigit() }
        return digits.toIntOrNull()
    }

    private fun inflate(raw: ByteArray): ByteArray? {
        if (raw.isEmpty()) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(raw)
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && inflater.needsInput()) break
                if (n == 0) break
                out.write(buffer, 0, n)
                if (out.size() > 8000 * 8000) return null
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }
}
