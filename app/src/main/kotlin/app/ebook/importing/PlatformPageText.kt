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
                        app.ebook.core.formats.PageExtractLog.source = "glyph-matrix"
                        android.util.Log.i(
                            "EbookTts",
                            "pdf-text page=$index src=glyph-matrix objects=${fromObjects.size} words=${laid.words.size} " +
                                "pagePt=${page.width}x${page.height} firstTop=${laid.words.minByOrNull { it.start }?.top}",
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
                app.ebook.core.formats.PageExtractLog.source = "text-bounds"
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

    private fun inkBands(bitmap: android.graphics.Bitmap): List<Pair<Float, Float>> {
        val dark = BooleanArray(bitmap.height)
        var y = 0
        while (y < bitmap.height) {
            var count = 0
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                if (alpha > 16 && (red < 200 || green < 200 || blue < 200)) count++
                x += 4
            }
            dark[y] = count > 2
            y++
        }
        val bands = ArrayList<Pair<Float, Float>>()
        var row = 0
        while (row < bitmap.height) {
            if (!dark[row]) {
                row++
                continue
            }
            val start = row
            while (row < bitmap.height && dark[row]) row++
            if (row - start >= 2) {
                bands += (start.toFloat() / bitmap.height) to (row.toFloat() / bitmap.height)
            }
        }
        return bands
    }

    private fun firstInkRow(bitmap: android.graphics.Bitmap): Float? {
        var y = 0
        while (y < bitmap.height) {
            var dark = 0
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                if (alpha > 16 && (red < 210 || green < 210 || blue < 210)) dark++
                x += 3
            }
            if (dark > 2) return y.toFloat() / bitmap.height
            y += 2
        }
        return null
    }

    private fun align(page: android.graphics.pdf.PdfRenderer.Page, layout: PageLayout): PageLayout {
        if (layout.words.isEmpty() || page.width <= 0 || page.height <= 0) return layout
        // 180px merges neighbouring lines into one ink band (the device logged ink=1).
        val widthPx = 800
        val heightPx = (widthPx.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
        val bitmap = android.graphics.Bitmap.createBitmap(
            widthPx,
            heightPx,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        return try {
            // A fresh bitmap is transparent black. Counting those pixels as ink
            // made the whole page one band, so the snap never ran (device ink=1).
            bitmap.eraseColor(android.graphics.Color.WHITE)
            val matrix = android.graphics.Matrix()
            matrix.setScale(widthPx.toFloat() / page.width, heightPx.toFloat() / page.height)
            page.render(bitmap, null, matrix, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val inkTop = firstInkRow(bitmap)
            val upright = if (inkTop != null) PageLayout.uprightAgainstTopInk(layout, inkTop) else layout
            val bands = inkBands(bitmap)
            app.ebook.core.formats.PageExtractLog.inkBands = bands.size
            app.ebook.core.formats.PageExtractLog.lines = upright.lines.size
            val first = upright.words.minByOrNull { it.start }
            app.ebook.core.formats.PageExtractLog.rawTop = first?.top ?: Float.NaN
            app.ebook.core.formats.PageExtractLog.pageHeight = page.height.toFloat()
            if (bands.size >= upright.lines.size && upright.lines.isNotEmpty()) {
                return app.ebook.core.formats.PageLayout.snapLinesToInk(upright, bands)
            }
            android.util.Log.i(
                "EbookTts",
                "ink-skip bitmap=${widthPx}x${heightPx} bands=${bands.size} lines=${upright.lines.size} " +
                    "reason=fewer-bands-than-lines",
            )
            upright
        } catch (_: Exception) {
            layout
        } finally {
            bitmap.recycle()
        }
    }

    @RequiresApi(35)
    private fun glyphRuns(page: android.graphics.pdf.PdfRenderer.Page): List<PdfGlyphRun> {
        // getPageObjects is 36.1. API 35 and 36.0 must not call it; those devices
        // already took the content-stream path before this fallback.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA ||
            Build.VERSION.SDK_INT_FULL < Build.VERSION_CODES_FULL.BAKLAVA_1
        ) {
            android.util.Log.i(
                "EbookTts",
                "pdf-text src=glyph-matrix-skipped reason=api sdk=${Build.VERSION.SDK_INT}",
            )
            return emptyList()
        }
        return glyphRunsFromPageObjects(page)
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private fun glyphRunsFromPageObjects(page: android.graphics.pdf.PdfRenderer.Page): List<PdfGlyphRun> {
        if (runCatching { Class.forName("android.graphics.pdf.component.PdfPageTextObject") }.isFailure) {
            return emptyList()
        }
        val objects = page.pageObjects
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
