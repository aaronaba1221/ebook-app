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
import app.ebook.core.formats.PdfGlyphLayout
import app.ebook.core.formats.PdfGlyphRun
import app.ebook.core.formats.RawRect
import android.graphics.pdf.component.PdfPageTextObject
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
                val fromObjects = glyphRuns(page)
                if (fromObjects.isNotEmpty()) {
                    // Glyph matrices are PDF user space: origin at the bottom left.
                    val laid = align(
                        page,
                        PdfGlyphLayout.layout(fromObjects, page.width.toFloat(), page.height.toFloat(), yUp = true),
                    )
                    if (laid.words.isNotEmpty()) {
                        android.util.Log.i(
                            "EbookTts",
                            "pdf-text page=$index objects=${fromObjects.size} words=${laid.words.size} " +
                                "pagePt=${page.width}x${page.height}",
                        )
                        return laid
                    }
                }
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
                val layout = align(
                    page,
                    when {
                        rects.isNotEmpty() -> PageLayout.fitFractions(PageLayout.placeLines(spoken, rects, width, height))
                        else -> boxesFromSearch(page, spoken, width, height)
                    },
                )
                val first = rects.firstOrNull()
                android.util.Log.i(
                    "EbookTts",
                    "pdf-text page=$index runs=${contents.size} rects=${rects.size} " +
                        "pagePt=${width.toInt()}x${height.toInt()} words=${layout.words.size} " +
                        "first=${first?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "none"}",
                )
                layout
            }
        }         finally {
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
    }

    @RequiresApi(35)
    private fun boxesFromSearch(
        page: android.graphics.pdf.PdfRenderer.Page,
        text: String,
        width: Float,
        height: Float,
    ): PageLayout {
        val placed = ArrayList<Pair<String, app.ebook.core.formats.PageSpan>>()
        for (match in Regex("\\S+").findAll(text)) {
            val hits = runCatching { page.searchText(match.value) }.getOrNull().orEmpty()
            val hit = hits.minByOrNull { kotlin.math.abs(it.textStartIndex - match.range.first) } ?: continue
            val rect = hit.bounds.firstOrNull() ?: continue
            // searchText rectangles use the same axis as the bitmap: origin at the top left.
            val span = app.ebook.core.formats.PageSpan(
                start = 0,
                end = 0,
                left = (kotlin.math.min(rect.left, rect.right) / width).coerceIn(0f, 1f),
                top = (kotlin.math.min(rect.top, rect.bottom) / height).coerceIn(0f, 1f),
                right = (kotlin.math.max(rect.left, rect.right) / width).coerceIn(0f, 1f),
                bottom = (kotlin.math.max(rect.top, rect.bottom) / height).coerceIn(0f, 1f),
            )
            if (span.right <= span.left || span.bottom <= span.top) continue
            placed += match.value to span
        }
        if (placed.isEmpty()) return PageLayout(text, emptyList(), emptyList())
        return PageLayout.fromLineRuns(placed)
    }

    private fun lastInkRow(bitmap: android.graphics.Bitmap): Float? {
        var y = bitmap.height - 1
        while (y >= 0) {
            if (darkRow(bitmap, y)) return (y + 1).toFloat() / bitmap.height
            y -= 2
        }
        return null
    }

    private fun darkRow(bitmap: android.graphics.Bitmap, y: Int): Boolean {
        var dark = 0
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            if (red < 210 || green < 210 || blue < 210) dark++
            x += 3
        }
        return dark > 2
    }

    private fun firstInkRow(bitmap: android.graphics.Bitmap): Float? {
        var y = 0
        while (y < bitmap.height) {
            var dark = 0
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                if (red < 210 || green < 210 || blue < 210) dark++
                x += 3
            }
            if (dark > 2) return y.toFloat() / bitmap.height
            y += 2
        }
        return null
    }

    private fun align(page: android.graphics.pdf.PdfRenderer.Page, layout: PageLayout): PageLayout {
        if (layout.words.isEmpty() || page.width <= 0 || page.height <= 0) return layout
        val widthPx = 180
        val heightPx = (widthPx.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
        val bitmap = android.graphics.Bitmap.createBitmap(
            widthPx,
            heightPx,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        return try {
            val matrix = android.graphics.Matrix()
            matrix.setScale(widthPx.toFloat() / page.width, heightPx.toFloat() / page.height)
            page.render(bitmap, null, matrix, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val inkTop = firstInkRow(bitmap)
            val inkBottom = lastInkRow(bitmap)
            val upright = if (inkTop != null) PageLayout.uprightAgainstTopInk(layout, inkTop) else layout
            if (inkBottom != null) return PageLayout.anchorToInk(upright, inkBottom)
            PageLayout.upright(layout) { x, y ->
                val px = (x * (bitmap.width - 1)).toInt().coerceIn(0, bitmap.width - 1)
                val py = (y * (bitmap.height - 1)).toInt().coerceIn(0, bitmap.height - 1)
                var dark = 0
                for (dy in -2..2) {
                    for (dx in -3..3) {
                        val sx = (px + dx).coerceIn(0, bitmap.width - 1)
                        val sy = (py + dy).coerceIn(0, bitmap.height - 1)
                        val pixel = bitmap.getPixel(sx, sy)
                        val red = (pixel shr 16) and 0xFF
                        val green = (pixel shr 8) and 0xFF
                        val blue = pixel and 0xFF
                        if (red < 210 || green < 210 || blue < 210) dark++
                    }
                }
                dark
            }
        } catch (_: Exception) {
            layout
        } finally {
            bitmap.recycle()
        }
    }

    @RequiresApi(35)
    private fun glyphRuns(page: android.graphics.pdf.PdfRenderer.Page): List<PdfGlyphRun> {
        if (runCatching { Class.forName("android.graphics.pdf.component.PdfPageTextObject") }.isFailure) {
            return emptyList()
        }
        val objects = runCatching { page.pageObjects }.getOrNull() ?: return emptyList()
        val runs = ArrayList<PdfGlyphRun>()
        for (pair in objects) {
            val text = pair.second as? PdfPageTextObject ?: continue
            val run = PdfGlyphLayout.runFromMatrix(text.text, text.matrix, text.fontSize) ?: continue
            runs += run
        }
        return runs
    }

    /** Pdfium boxes are in PDF user space. Match them to the rendered bitmap. */
    fun matchedToBitmap(layout: PageLayout, pdf: File, index: Int): PageLayout {
        if (layout.words.isEmpty() || Build.VERSION.SDK_INT < 21) return layout
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(fd)
        return try {
            if (index !in 0 until renderer.pageCount) return layout
            renderer.openPage(index).use { page -> align(page, layout) }
        } catch (_: Exception) {
            layout
        } finally {
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
    }

}
