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
import app.ebook.core.formats.RawRect
import java.io.File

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
                val rects = ArrayList<RawRect>()
                val width = page.width.toFloat().coerceAtLeast(1f)
                val height = page.height.toFloat().coerceAtLeast(1f)
                for (content in contents) {
                    val piece = content.text
                    if (piece.isEmpty()) continue
                    if (raw.isNotEmpty() && !raw.endsWith("\n")) raw.append('\n')
                    raw.append(piece)
                    content.bounds.forEach { rect ->
                        rects += RawRect(rect.left, rect.top, rect.right, rect.bottom)
                    }
                }
                val source = raw.toString()
                val indexed = EmbeddedTextIndex.clean(source)
                val spoken = if (indexed.text.isBlank()) {
                    return null
                } else if (indexed.text.count { it == '\n' } == source.count { it == '\n' }) {
                    indexed.text
                } else {
                    source
                }
                val layout = if (rects.isEmpty()) {
                    PageLayout(spoken, emptyList(), emptyList())
                } else {
                    PageLayout.fitFractions(PageLayout.placeLines(spoken, rects, width, height))
                }
                val first = rects.firstOrNull()
                android.util.Log.i(
                    "EbookTts",
                    "pdf-text page=$index runs=${contents.size} rects=${rects.size} " +
                        "pagePt=${width.toInt()}x${height.toInt()} words=${layout.words.size} " +
                        "first=${first?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "none"}",
                )
                layout
            }
        } finally {
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
    }

}
