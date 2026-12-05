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
                    val yUp = baselineGrowsUp(page, fromObjects)
                    val laid = PdfGlyphLayout.layout(fromObjects, page.width.toFloat(), page.height.toFloat(), yUp)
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
                val layout = when {
                    rects.isNotEmpty() -> PageLayout.fitFractions(PageLayout.placeLines(spoken, rects, width, height))
                    else -> boxesFromSearch(page, spoken, width, height)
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

    @RequiresApi(35)
    private fun baselineGrowsUp(page: android.graphics.pdf.PdfRenderer.Page, runs: List<PdfGlyphRun>): Boolean {
        val height = page.height.toFloat().coerceAtLeast(1f)
        for (run in runs) {
            val word = run.text.trim().take(24)
            if (word.isEmpty()) continue
            val rect = runCatching { page.searchText(word) }.getOrNull()?.firstOrNull()?.bounds?.firstOrNull()
                ?: continue
            val down = kotlin.math.abs(run.baseline - rect.top)
            val up = kotlin.math.abs((height - run.baseline) - rect.top)
            return up < down
        }
        return false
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

}
