// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresApi
import app.ebook.core.formats.EmbeddedTextIndex
import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PageSpan
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Framework text runs on API 35. Each run's bounds are the line rectangle.
 * Older releases return null and the caller OCRs the page.
 */
internal object PlatformPageText {
    fun layout(pdf: File, index: Int): PageLayout? {
        if (Build.VERSION.SDK_INT >= 35 &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        ) {
            return PdfRenderGate.call(pdf) { read(pdf, index) }
        }
        return null
    }

    @RequiresApi(35)
    private fun read(pdf: File, index: Int): PageLayout? {
        if (index < 0) return null
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(fd)
        } catch (error: Exception) {
            runCatching { fd.close() }
            throw error
        }
        return try {
            if (index >= renderer.pageCount) return null
            renderer.openPage(index).use { page ->
                val contents = page.textContents
                if (contents.isEmpty()) return null
                val raw = StringBuilder()
                val ranges = ArrayList<Pair<IntRange, PageSpan>>()
                val width = page.width.toFloat().coerceAtLeast(1f)
                val height = page.height.toFloat().coerceAtLeast(1f)
                for (content in contents) {
                    val piece = content.text
                    if (piece.isEmpty()) continue
                    if (raw.isNotEmpty()) raw.append('\n')
                    val textStart = raw.length
                    raw.append(piece)
                    val boxes = content.bounds.mapNotNull { rect ->
                        PageLayout.pdfUserBox(
                            rect.left,
                            rect.right,
                            min(rect.top, rect.bottom),
                            max(rect.top, rect.bottom),
                            width,
                            height,
                        )
                    }
                    ranges += slices(piece, textStart, boxes)
                }
                val indexed = EmbeddedTextIndex.clean(raw.toString())
                if (indexed.text.isBlank()) return null
                if (ranges.isEmpty()) {
                    PageLayout(indexed.text, emptyList(), emptyList())
                } else {
                    PageLayout.fromRawLines(ranges, indexed.text, indexed.rawIndex)
                }
            }
        } finally {
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
    }

    private fun slices(piece: String, origin: Int, boxes: List<PageSpan>): List<Pair<IntRange, PageSpan>> {
        if (boxes.isEmpty()) return emptyList()
        if (boxes.size == 1) return listOf((origin until origin + piece.length) to boxes[0])
        val out = ArrayList<Pair<IntRange, PageSpan>>(boxes.size)
        var cursor = 0
        val share = piece.length.toFloat() / boxes.size
        for (index in boxes.indices) {
            val end = if (index == boxes.lastIndex) piece.length else (share * (index + 1)).toInt().coerceIn(cursor, piece.length)
            if (end > cursor) out += (origin + cursor until origin + end) to boxes[index]
            cursor = end
        }
        return out
    }
}
