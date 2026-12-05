// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import kotlin.math.abs
import kotlin.math.hypot

/**
 * One PDF text run in user space: origin at the bottom left, [baseline] on the
 * text baseline, [fontSize] in page points. [PageLayout] words are fractions of
 * the page image, origin at the top left, so a tap on the bitmap can hit them.
 */
data class PdfGlyphRun(
    val text: String,
    val left: Float,
    val baseline: Float,
    val fontSize: Float,
    /** Advance in page points. Null uses the gap to the next run on the same line. */
    val width: Float? = null,
)

object PdfGlyphLayout {
    /**
     * Reading order is columns left to right, then lines from the top of the page,
     * then glyphs left to right. PDF object order is not that order.
     */
    fun readingOrder(runs: List<PdfGlyphRun>, pageWidth: Float, yUp: Boolean = false): List<PdfGlyphRun> {
        if (runs.size < 2) return runs
        val heights = runs.map { it.fontSize.coerceAtLeast(1f) }.sorted()
        val slop = (heights[heights.size / 2] * 0.5f).coerceAtLeast(1.5f)
        val byPosition = if (yUp) {
            runs.sortedWith(compareByDescending<PdfGlyphRun> { it.baseline }.thenBy { it.left })
        } else {
            runs.sortedWith(compareBy<PdfGlyphRun> { it.baseline }.thenBy { it.left })
        }
        val lines = ArrayList<MutableList<PdfGlyphRun>>()
        for (run in byPosition) {
            val line = lines.lastOrNull()
            val anchor = line?.firstOrNull()?.baseline
            if (line == null || anchor == null || abs(run.baseline - anchor) > slop) {
                lines += mutableListOf(run)
            } else {
                line += run
            }
        }
        lines.forEach { line -> line.sortBy { it.left } }
        val gap = pageWidth * 0.18f
        val columns = ArrayList<MutableList<PdfGlyphRun>>()
        fun columnAt(x: Float): MutableList<PdfGlyphRun> {
            val found = columns.firstOrNull { column ->
                val left = column.minOf { it.left }
                val right = column.maxOf { it.left }
                x in (left - gap)..(right + gap)
            }
            if (found != null) return found
            val created = mutableListOf<PdfGlyphRun>()
            columns += created
            return created
        }
        for (line in lines) {
            var previous: PdfGlyphRun? = null
            for (run in line) {
                val prev = previous
                val column = if (prev != null && run.left - prev.left <= gap) {
                    columns.firstOrNull { prev in it } ?: columnAt(run.left)
                } else {
                    columnAt(run.left)
                }
                column += run
                previous = run
            }
        }
        return columns.sortedBy { column -> column.minOf { it.left } }.flatten()
    }

    fun layout(runs: List<PdfGlyphRun>, pageWidth: Float, pageHeight: Float, yUp: Boolean = false): PageLayout {
        if (pageWidth <= 0f || pageHeight <= 0f) return PageLayout.EMPTY
        val ordered = readingOrder(runs, pageWidth, yUp)
        val placed = ArrayList<Pair<String, PageSpan>>()
        var index = 0
        while (index < ordered.size) {
            val line = ArrayList<PdfGlyphRun>()
            val anchor = ordered[index].baseline
            val slop = ordered[index].fontSize.coerceAtLeast(1f) * 0.5f
            while (index < ordered.size && abs(ordered[index].baseline - anchor) <= slop &&
                (line.isEmpty() || ordered[index].left + 0.5f >= line.last().left)
            ) {
                line += ordered[index]
                index++
            }
            val pieces = ArrayList<Pair<String, PageSpan>>()
            line.forEachIndexed { at, run ->
                val text = run.text.replace('\u0000', ' ').trim()
                if (text.isEmpty()) return@forEachIndexed
                val size = run.fontSize.coerceAtLeast(1f)
                val next = line.getOrNull(at + 1)
                val width = when {
                    run.width != null && run.width > 0.4f -> run.width
                    next != null && next.left > run.left + 0.4f -> next.left - run.left
                    else -> (text.length * size * 0.5f).coerceAtLeast(size * 0.4f)
                }
                val topPt = topPoint(run.baseline, size, pageHeight, yUp)
                val bottomPt = bottomPoint(run.baseline, size, pageHeight, yUp)
                val span = PageSpan(
                    start = 0,
                    end = 0,
                    left = (run.left / pageWidth).coerceIn(0f, 1f),
                    top = (topPt / pageHeight).coerceIn(0f, 1f),
                    right = ((run.left + width) / pageWidth).coerceIn(0f, 1f),
                    bottom = (bottomPt / pageHeight).coerceIn(0f, 1f),
                )
                if (span.right <= span.left || span.bottom <= span.top) return@forEachIndexed
                pieces += text to span
            }
            if (pieces.isNotEmpty()) {
                val text = pieces.joinToString(" ") { it.first }
                val box = PageSpan(
                    start = 0,
                    end = 0,
                    left = pieces.minOf { it.second.left },
                    top = pieces.minOf { it.second.top },
                    right = pieces.maxOf { it.second.right },
                    bottom = pieces.maxOf { it.second.bottom },
                )
                placed += text to box
            }
        }
        if (placed.isEmpty()) return PageLayout.EMPTY
        return PageLayout.fromLineRuns(placed)
    }

    /**
     * Glyph top in page points, origin at the top of the bitmap.
     * PDF user space measures the baseline from the bottom, and the ink starts
     * one ascent above that baseline. Helvetica's ascent is about 0.72 em.
     */
    fun topFraction(baseline: Float, fontSize: Float, pageHeight: Float): Float {
        if (pageHeight <= 0f) return 0f
        return (topPoint(baseline, fontSize, pageHeight, yUp = true) / pageHeight).coerceIn(0f, 1f)
    }

    private fun topPoint(baseline: Float, fontSize: Float, pageHeight: Float, yUp: Boolean): Float {
        val ascent = fontSize.coerceAtLeast(1f) * 0.72f
        return if (yUp) pageHeight - (baseline + ascent) else baseline - ascent
    }

    private fun bottomPoint(baseline: Float, fontSize: Float, pageHeight: Float, yUp: Boolean): Float {
        val descent = fontSize.coerceAtLeast(1f) * 0.2f
        return if (yUp) pageHeight - (baseline - descent) else baseline + descent
    }

    /** Android [android.graphics.Matrix] values, or a 6-number PDF text matrix. */
    fun runFromMatrix(text: String, matrix: FloatArray, fontSize: Float): PdfGlyphRun? {
        if (text.isBlank() || matrix.size < 6) return null
        val (x, y, _, scaleY) = if (matrix.size >= 9) {
            Quad(matrix[2], matrix[5], hypot(matrix[0], matrix[1]), hypot(matrix[3], matrix[4]))
        } else {
            Quad(matrix[4], matrix[5], hypot(matrix[0], matrix[1]), hypot(matrix[2], matrix[3]))
        }
        val size = when {
            scaleY > fontSize * 0.5f && scaleY < fontSize * 4f -> scaleY
            fontSize > 0f -> fontSize * scaleY.coerceIn(0.2f, 8f)
            else -> scaleY.coerceAtLeast(1f)
        }
        return PdfGlyphRun(text, x, y, size.coerceAtLeast(1f))
    }

    private data class Quad(val x: Float, val y: Float, val scaleX: Float, val scaleY: Float)
}
