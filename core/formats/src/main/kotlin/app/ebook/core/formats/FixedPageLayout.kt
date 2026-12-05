// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One rectangle on a fixed page, in fractions of the page (0..1, origin at the top left).
 * [start] and [end] are offsets into [PageLayout.text], end exclusive.
 */
/** A line rectangle in page points, before it is mapped onto the view. */
data class RawRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** What produced the boxes the reader is showing. The page-tap log prints these. */
object PageExtractLog {
    @Volatile var source: String = ""
    @Volatile var cache: String = ""
    @Volatile var rawTop: Float = Float.NaN
    @Volatile var pageHeight: Float = Float.NaN
    @Volatile var inkBands: Int = 0
    @Volatile var lines: Int = 0
    @Volatile var media: String = ""
    @Volatile var crop: String = ""
    /** First few line tops, so a page-tap log can show the body line and not only the title. */
    @Volatile var lineTops: String = ""

    fun noteLayout(layout: PageLayout) {
        rawTop = layout.words.minByOrNull { it.start }?.top ?: Float.NaN
        lines = layout.lines.size
        lineTops = layout.lines.sortedBy { it.top }.take(4).joinToString(",") { span ->
            String.format(Locale.US, "%.4f", span.top)
        }
    }
}

data class PageSpan(
    val start: Int,
    val end: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun overlaps(range: IntRange): Boolean {
        val otherEnd = range.last + 1
        return start < otherEnd && end > range.first
    }
}

data class PageBands(val sentence: List<PageSpan>, val line: PageSpan?)

/**
 * The text of one fixed page and the boxes that tint it.
 * [lines] are the accurate geometry. [words] sit inside those lines.
 */
data class PageLayout(
    val text: String,
    val words: List<PageSpan>,
    val lines: List<PageSpan>,
) {
    fun bands(offset: Int, sentences: List<IntRange>): PageBands {
        if (text.isEmpty() || offset !in text.indices) return PageBands(emptyList(), null)
        val sentence = sentences.firstOrNull { offset in it }
            ?: (offset until (offset + 1).coerceAtMost(text.length))
        val wordBoxes = words.filter { it.overlaps(sentence) }
        val sentenceBoxes = wordBoxes.ifEmpty { lines.filter { it.overlaps(sentence) } }
        val line = lines.firstOrNull { offset in it.start until it.end }
            ?: lines.lastOrNull { it.start <= offset }
        return PageBands(sentenceBoxes, line)
    }

    fun encodeBoxes(): String = buildString {
        for (word in words) append(encode("W", word))
        for (line in lines) append(encode("L", line))
    }

    companion object {
        val EMPTY = PageLayout("", emptyList(), emptyList())

        /**
         * Line rectangles in the order they are read, in page points.
         * Android's text API lists lines top to bottom. When the next line's top is
         * greater, y grows down and the rect is already in view space. When the next
         * line's top is smaller, y grows up (PDF user space) and the axis is flipped.
         * Each line of [text] is paired with one rectangle. A blob with no newlines is
         * split on spaces so a word is not painted across the wrong line.
         */
        fun placeLines(
            text: String,
            rects: List<RawRect>,
            pageWidth: Float,
            pageHeight: Float,
        ): PageLayout {
            if (text.isBlank() || pageWidth <= 0f || pageHeight <= 0f || rects.isEmpty()) {
                return PageLayout(text, emptyList(), emptyList())
            }
            val down = yGrowsDown(rects)
            val boxes = rects.map { rect ->
                val y0 = min(rect.top, rect.bottom)
                val y1 = max(rect.top, rect.bottom)
                val top = if (down) y0 / pageHeight else (pageHeight - y1) / pageHeight
                val bottom = if (down) y1 / pageHeight else (pageHeight - y0) / pageHeight
                PageSpan(
                    0,
                    0,
                    min(rect.left, rect.right) / pageWidth,
                    top.coerceIn(0f, 1f),
                    max(rect.left, rect.right) / pageWidth,
                    bottom.coerceIn(0f, 1f),
                )
            }
            val lines = splitToRects(text, boxes)
            return fromLineRuns(lines)
        }

        private fun splitToRects(text: String, boxes: List<PageSpan>): List<Pair<String, PageSpan>> {
            val explicit = text.split('\n')
            val pieces = if (explicit.size == boxes.size) {
                explicit
            } else {
                chunks(text, boxes.size)
            }
            return pieces.mapIndexedNotNull { index, piece ->
                val box = boxes.getOrNull(index) ?: return@mapIndexedNotNull null
                val trimmed = piece.trim()
                if (trimmed.isEmpty()) null else trimmed to box
            }
        }

        /** [count] pieces of [text], breaking on whitespace near each share. */
        private fun chunks(text: String, count: Int): List<String> {
            if (count <= 1) return listOf(text)
            val out = ArrayList<String>(count)
            var cursor = 0
            for (index in 0 until count) {
                if (index == count - 1) {
                    out += text.substring(cursor)
                    break
                }
                val share = text.length * (index + 1) / count
                var cut = share.coerceIn(cursor, text.length)
                val window = text.substring(cursor, text.length)
                val relative = (cut - cursor).coerceIn(0, window.length)
                val back = window.lastIndexOf(' ', relative)
                val forward = window.indexOf(' ', relative)
                cut = when {
                    back >= 0 && relative - back < 24 -> cursor + back
                    forward >= 0 && forward - relative < 24 -> cursor + forward
                    else -> cut
                }
                if (cut <= cursor) cut = (cursor + 1).coerceAtMost(text.length)
                out += text.substring(cursor, cut)
                cursor = cut
                while (cursor < text.length && text[cursor].isWhitespace()) cursor++
            }
            return out
        }

        /** True when successive line tops move downward. */
        fun yGrowsDown(rects: List<RawRect>): Boolean {
            var down = 0
            var up = 0
            for (index in 0 until rects.lastIndex) {
                val delta = rects[index + 1].top - rects[index].top
                if (delta > 0.5f) down++ else if (delta < -0.5f) up++
            }
            if (down == 0 && up == 0) return true
            return down >= up
        }

        /** PDF user space: origin at the bottom left, y growing up. */
        fun pdfUserBox(
            left: Float,
            right: Float,
            bottom: Float,
            top: Float,
            pageWidth: Float,
            pageHeight: Float,
        ): PageSpan? {
            if (pageWidth <= 0f || pageHeight <= 0f) return null
            val x0 = min(left, right) / pageWidth
            val x1 = max(left, right) / pageWidth
            val yTop = (pageHeight - max(top, bottom)) / pageHeight
            val yBottom = (pageHeight - min(top, bottom)) / pageHeight
            if (x1 <= x0 || yBottom <= yTop) return null
            return PageSpan(0, 0, x0, yTop, x1, yBottom)
        }

        /**
         * One box per character of [text]. Whitespace separates words.
         * A newline, or a jump in the vertical centre, starts a line.
         */
        fun fromCharBoxes(text: String, boxes: List<PageSpan?>): PageLayout {
            val words = ArrayList<PageSpan>()
            var i = 0
            while (i < text.length) {
                if (text[i].isWhitespace()) {
                    i++
                    continue
                }
                val start = i
                while (i < text.length && !text[i].isWhitespace()) i++
                val slice = if (start >= boxes.size) emptyList() else boxes.subList(start, min(i, boxes.size))
                val box = union(slice.filterNotNull()) ?: continue
                words += box.copy(start = start, end = i)
            }
            return PageLayout(text, words, linesOf(text, words))
        }

        /**
         * One spoken string, one box list, one order. Words are read down the left
         * column, then the right column. A full-width line stays above or below them.
         */
        fun fromVisualWords(items: List<Pair<String, PageSpan>>): PageLayout {
            val words = items.mapNotNull { (raw, box) ->
                val text = raw.trim()
                if (text.isEmpty() || box.right <= box.left || box.bottom <= box.top) null else text to box
            }
            if (words.isEmpty()) return EMPTY
            val bands = horizontalBands(words)
            val narrow = words.filter { it.second.right - it.second.left < 0.55f }
            val bandGutters = bands.mapNotNull { columnGutter(it.map { word -> word.second }) }
            val gutter = columnGutter(narrow.map { it.second })
                ?: bandGutters.takeIf { it.isNotEmpty() }?.sorted()?.get(bandGutters.size / 2)
            if (gutter == null) return fromLineRuns(words.sortedBy { it.second.top })
            val headers = ArrayList<Pair<String, PageSpan>>()
            val footers = ArrayList<Pair<String, PageSpan>>()
            val left = ArrayList<Pair<String, PageSpan>>()
            val right = ArrayList<Pair<String, PageSpan>>()
            var bodyStarted = false
            for (word in words.sortedBy { it.second.top }) {
                val box = word.second
                val spans = box.left < gutter - 0.015f && box.right > gutter + 0.015f
                if (spans) {
                    if (bodyStarted) footers += word else headers += word
                } else {
                    bodyStarted = true
                    if ((box.left + box.right) / 2f < gutter) left += word else right += word
                }
            }
            val byPosition = compareBy<Pair<String, PageSpan>>({ it.second.top }, { it.second.left })
            left.sortWith(byPosition)
            right.sortWith(byPosition)
            return fromLineRuns(
                joinLine(headers) + joinLine(left) + joinLine(right) + joinLine(footers),
            )
        }

        /** Words on one baseline become one line. A column is not one box per word. */
        fun joinLine(words: List<Pair<String, PageSpan>>): List<Pair<String, PageSpan>> {
            if (words.isEmpty()) return words
            val sorted = words.sortedWith(compareBy({ it.second.top }, { it.second.left }))
            val lines = ArrayList<MutableList<Pair<String, PageSpan>>>()
            for (word in sorted) {
                val line = lines.lastOrNull()
                val height = line?.maxOf { it.second.bottom - it.second.top } ?: 0.02f
                val top = line?.minOf { it.second.top } ?: word.second.top
                if (line == null || kotlin.math.abs(word.second.top - top) > height * 0.7f) {
                    lines += mutableListOf(word)
                } else {
                    line += word
                }
            }
            return lines.map { line ->
                val text = line.joinToString(" ") { it.first }
                val box = PageSpan(
                    start = 0,
                    end = 0,
                    left = line.minOf { it.second.left },
                    top = line.minOf { it.second.top },
                    right = line.maxOf { it.second.right },
                    bottom = line.maxOf { it.second.bottom },
                )
                text to box
            }
        }

        /** One visual row. A masthead and a body row are separate bands, so each can have its own gutter. */
        fun horizontalBands(words: List<Pair<String, PageSpan>>): List<List<Pair<String, PageSpan>>> {
            val sorted = words.sortedBy { it.second.top }
            val bands = ArrayList<MutableList<Pair<String, PageSpan>>>()
            for (word in sorted) {
                val band = bands.lastOrNull()
                val bottom = band?.maxOf { it.second.bottom } ?: word.second.bottom
                if (band == null || word.second.top > bottom - 0.004f) {
                    bands += mutableListOf(word)
                } else {
                    band += word
                }
            }
            return bands
        }

        /**
         * The quiet vertical strip between two columns, as a fraction of the page width.
         * Word boxes are projected onto x; the gutter is the widest near-empty run in the middle.
         */
        fun columnGutter(boxes: List<PageSpan>): Float? {
            val narrow = boxes.filter { it.right - it.left < 0.55f }
            if (narrow.size < 2) return null
            val bins = 48
            val hist = IntArray(bins)
            for (box in narrow) {
                val start = (box.left.coerceIn(0f, 0.999f) * bins).toInt()
                val end = (box.right.coerceIn(0f, 0.999f) * bins).toInt()
                for (bin in start..end) hist[bin]++
            }
            val peak = hist.maxOrNull()?.coerceAtLeast(1) ?: return null
            var bestStart = -1
            var bestLength = 0
            var runStart = 0
            var run = 0
            val from = (bins * 0.28f).toInt()
            val to = (bins * 0.72f).toInt()
            for (bin in from..to) {
                if (hist[bin] * 8 < peak) {
                    if (run == 0) runStart = bin
                    run++
                    if (run > bestLength) {
                        bestLength = run
                        bestStart = runStart
                    }
                } else {
                    run = 0
                }
            }
            if (bestLength < 2) return null
            val inkBefore = (0 until bestStart).any { hist[it] > 0 }
            val inkAfter = (bestStart + bestLength until bins).any { hist[it] > 0 }
            if (!inkBefore || !inkAfter) return null
            return (bestStart + bestLength / 2f) / bins
        }

        /** PDF user space puts the title at the bottom of a top-left bitmap. Flip it back. */
        fun flippedVertically(layout: PageLayout): PageLayout = layout.copy(
            words = layout.words.map { it.copy(top = 1f - it.bottom, bottom = 1f - it.top) },
            lines = layout.lines.map { it.copy(top = 1f - it.bottom, bottom = 1f - it.top) },
        )

        /**
         * [sample] is how much ink is at a page fraction. When the mirror of the
         * first words has the ink, the boxes were stored with a bottom-left origin.
         */
        fun upright(layout: PageLayout, sample: (Float, Float) -> Int): PageLayout {
            val word = layout.words.minByOrNull { it.start } ?: return layout
            val x = ((word.left + word.right) / 2f).coerceIn(0f, 1f)
            val y = ((word.top + word.bottom) / 2f).coerceIn(0f, 1f)
            val here = sample(x, y)
            val there = sample(x, (1f - y).coerceIn(0f, 1f))
            return if (there > here) flippedVertically(layout) else layout
        }

        /**
         * Put each text line on the ink band of the same index. An extra leading
         * band is a title the text list skipped, so it is dropped. A single shift
         * of every box onto the last ink row is not used: that pushed the title
         * down the page.
         */
        fun snapLinesToInk(layout: PageLayout, bands: List<Pair<Float, Float>>): PageLayout {
            if (layout.lines.isEmpty() || bands.isEmpty()) return layout
            val lines = layout.lines.sortedBy { it.top }
            val ink = when {
                bands.size == lines.size -> bands
                bands.size == lines.size + 1 -> bands.drop(1)
                bands.size > lines.size -> bands.takeLast(lines.size)
                else -> return layout
            }
            if (ink.size != lines.size) return layout
            val assigned = lines.zip(ink)
            fun place(span: PageSpan): PageSpan {
                val line = assigned.minByOrNull { (old, _) ->
                    val center = (old.top + old.bottom) / 2f
                    val y = (span.top + span.bottom) / 2f
                    kotlin.math.abs(center - y)
                } ?: return span
                val (old, band) = line
                val oldHeight = (old.bottom - old.top).coerceAtLeast(0.001f)
                val fraction = ((span.top - old.top) / oldHeight).coerceIn(0f, 1f)
                val height = (span.bottom - span.top).coerceAtLeast(0.004f)
                val top = band.first + fraction * (band.second - band.first)
                return span.copy(top = top.coerceIn(0f, 1f), bottom = (top + height).coerceIn(0f, 1f))
            }
            return layout.copy(words = layout.words.map(::place), lines = layout.lines.map(::place))
        }

        /**
         * A constant upward bias (the baseline was read a few lines too high) is
         * removed by seating the last line on the last ink. A large gap is a
         * mirror, which [uprightAgainstTopInk] handles, and is left alone.
         */
        fun anchorToInk(layout: PageLayout, inkBottom: Float): PageLayout {
            if (layout.lines.isEmpty()) return layout
            val last = layout.lines.maxOf { it.bottom }
            val shift = inkBottom - last
            if (kotlin.math.abs(shift) < 0.008f || kotlin.math.abs(shift) > 0.15f) return layout
            fun move(span: PageSpan) = span.copy(
                top = (span.top + shift).coerceIn(0f, 1f),
                bottom = (span.bottom + shift).coerceIn(0f, 1f),
            )
            return layout.copy(words = layout.words.map(::move), lines = layout.lines.map(::move))
        }

        /** The first word of the page should sit on the first line of ink, not its mirror. */
        fun uprightAgainstTopInk(layout: PageLayout, inkTop: Float): PageLayout {
            val word = layout.words.minByOrNull { it.start } ?: return layout
            val y = (word.top + word.bottom) / 2f
            return if (y > inkTop + 0.2f) flippedVertically(layout) else layout
        }

        /**
         * Each run is one extracted line (a PdfRenderer text run, for example).
         * The line box is the run's own rectangle. Words divide that box by character count.
         */
        fun fromLineRuns(runs: List<Pair<String, PageSpan>>): PageLayout {
            val text = StringBuilder()
            val words = ArrayList<PageSpan>()
            val lines = ArrayList<PageSpan>()
            for ((index, run) in runs.withIndex()) {
                if (index > 0 && text.isNotEmpty()) text.append('\n')
                val lineStart = text.length
                text.append(run.first)
                val lineEnd = text.length
                if (lineEnd > lineStart) lines += run.second.copy(start = lineStart, end = lineEnd)
                words += sliceWords(run.first, lineStart, run.second)
            }
            return PageLayout(text.toString(), words, lines)
        }

        /** [rawIndex] maps each character of [cleaned] back to the raw string. Line ranges address the raw string. */
        fun fromRawLines(
            lineRanges: List<Pair<IntRange, PageSpan>>,
            cleaned: String,
            rawIndex: IntArray,
        ): PageLayout {
            if (cleaned.isEmpty()) return EMPTY
            val runs = ArrayList<Pair<String, PageSpan>>()
            for ((range, box) in lineRanges) {
                var start = -1
                var end = -1
                for (i in rawIndex.indices) {
                    if (rawIndex[i] in range) {
                        if (start < 0) start = i
                        end = i + 1
                    }
                }
                if (start < 0 || end <= start) continue
                val piece = cleaned.substring(start, end).trim('\n', '\r')
                if (piece.isEmpty()) continue
                runs += piece to box
            }
            if (runs.isEmpty()) return PageLayout(cleaned, emptyList(), emptyList())
            return fromLineRuns(runs)
        }

        /**
         * Boxes from a text layer are sometimes still in page points, or were divided
         * by the page size twice and collapsed into a corner. Either way a tap misses
         * and the highlight is invisible. Boxes already in 0..1 are left alone.
         * A single box that covers most of the page is too coarse to be a word.
         */
        fun fitFractions(layout: PageLayout): PageLayout {
            if (layout.words.isEmpty() && layout.lines.isEmpty()) return layout
            val boxes = layout.words + layout.lines
            val minX = boxes.minOf { min(it.left, it.right) }
            val maxX = boxes.maxOf { max(it.left, it.right) }
            val minY = boxes.minOf { min(it.top, it.bottom) }
            val maxY = boxes.maxOf { max(it.top, it.bottom) }
            val width = maxX - minX
            val height = maxY - minY
            val fractions = minX >= -0.02f && minY >= -0.02f && maxX <= 1.02f && maxY <= 1.02f &&
                width > 0.05f && height > 0.02f
            fun scale(span: PageSpan): PageSpan {
                if (fractions || width <= 0f || height <= 0f) return span
                val left = (min(span.left, span.right) - minX) / width
                val right = (max(span.left, span.right) - minX) / width
                val top = (min(span.top, span.bottom) - minY) / height
                val bottom = (max(span.top, span.bottom) - minY) / height
                return span.copy(
                    left = left.coerceIn(0f, 1f),
                    right = right.coerceIn(0f, 1f),
                    top = top.coerceIn(0f, 1f),
                    bottom = bottom.coerceIn(0f, 1f),
                )
            }
            val scaledLines = layout.lines.map { limitHeight(scale(it)) }
            val sourceWords = if (layout.words.isNotEmpty()) {
                layout.words
            } else {
                scaledLines.map { line ->
                    line.copy(
                        start = line.start.coerceIn(0, layout.text.length),
                        end = line.end.coerceIn(0, layout.text.length),
                    )
                }
            }
            val words = sourceWords.flatMap { word ->
                val scaled = if (layout.words.isEmpty()) word else limitHeight(scale(word))
                val slice = layout.text.substring(
                    scaled.start.coerceIn(0, layout.text.length),
                    scaled.end.coerceIn(0, layout.text.length),
                )
                val wide = scaled.right - scaled.left > 0.45f && slice.any { it.isWhitespace() }
                if (wide) sliceWords(slice, scaled.start, scaled) else listOf(scaled)
            }
            return layout.copy(words = words, lines = scaledLines)
        }

        private fun limitHeight(span: PageSpan): PageSpan {
            val height = span.bottom - span.top
            if (height <= 0.12f) return span
            val mid = (span.top + span.bottom) / 2f
            return span.copy(top = (mid - 0.03f).coerceAtLeast(0f), bottom = (mid + 0.03f).coerceAtMost(1f))
        }

        fun decode(text: String, encoded: String): PageLayout {
            val words = ArrayList<PageSpan>()
            val lines = ArrayList<PageSpan>()
            for (line in encoded.lineSequence()) {
                if (line.isBlank()) continue
                val parts = line.split(' ')
                if (parts.size != 7) continue
                val span = PageSpan(
                    parts[1].toIntOrNull() ?: continue,
                    parts[2].toIntOrNull() ?: continue,
                    parts[3].toFloatOrNull() ?: continue,
                    parts[4].toFloatOrNull() ?: continue,
                    parts[5].toFloatOrNull() ?: continue,
                    parts[6].toFloatOrNull() ?: continue,
                )
                when (parts[0]) {
                    "W" -> words += span
                    "L" -> lines += span
                }
            }
            return PageLayout(text, words, lines)
        }

        private fun encode(kind: String, span: PageSpan): String =
            "%s %d %d %s %s %s %s\n".format(
                Locale.US,
                kind,
                span.start,
                span.end,
                span.left.fmt(),
                span.top.fmt(),
                span.right.fmt(),
                span.bottom.fmt(),
            )

        private fun Float.fmt(): String = "%.5f".format(Locale.US, this)

        private fun union(boxes: List<PageSpan>): PageSpan? {
            val real = boxes.filter { it.right > it.left && it.bottom > it.top }
            if (real.isEmpty()) return null
            return PageSpan(
                0,
                0,
                real.minOf { it.left },
                real.minOf { it.top },
                real.maxOf { it.right },
                real.maxOf { it.bottom },
            )
        }

        private fun sliceWords(text: String, origin: Int, box: PageSpan): List<PageSpan> {
            if (text.isEmpty()) return emptyList()
            val width = box.right - box.left
            val out = ArrayList<PageSpan>()
            var cursor = 0
            while (cursor < text.length) {
                if (text[cursor].isWhitespace()) {
                    cursor++
                    continue
                }
                val start = cursor
                while (cursor < text.length && !text[cursor].isWhitespace()) cursor++
                val left = box.left + width * (start.toFloat() / text.length)
                val right = box.left + width * (cursor.toFloat() / text.length)
                out += PageSpan(origin + start, origin + cursor, left, box.top, right, box.bottom)
            }
            return out
        }

        internal fun linesOf(text: String, words: List<PageSpan>): List<PageSpan> {
            if (words.isEmpty()) return emptyList()
            val groups = ArrayList<MutableList<PageSpan>>()
            for (word in words) {
                val open = groups.lastOrNull()
                val previous = open?.lastOrNull()
                if (open == null || previous == null || breaksLine(text, previous, word)) {
                    groups += mutableListOf(word)
                } else {
                    open += word
                }
            }
            val lines = ArrayList<PageSpan>(groups.size)
            for (index in groups.indices) {
                val group = groups[index]
                val box = union(group) ?: continue
                val start = group.first().start
                val end = if (index + 1 < groups.size) groups[index + 1].first().start else text.length
                lines += box.copy(start = start, end = end.coerceAtLeast(group.last().end))
            }
            return lines
        }

        private fun breaksLine(text: String, previous: PageSpan, next: PageSpan): Boolean {
            val gap = text.substring(previous.end.coerceIn(0, text.length), next.start.coerceIn(0, text.length))
            if (gap.contains('\n')) return true
            val height = (previous.bottom - previous.top).coerceAtLeast(0.004f)
            val previousMid = (previous.top + previous.bottom) / 2f
            val nextMid = (next.top + next.bottom) / 2f
            return abs(nextMid - previousMid) > height * 0.6f
        }
    }
}

/**
 * DjVu hidden text, as printed by `ddjvu_document_get_pagetext` (`word` detail).
 * Coordinates in the s-expression are page pixels with the origin at the bottom left.
 */
object DjvuHiddenText {
    fun parse(sexpr: String): PageLayout {
        val root = Reader(sexpr).parse() ?: return PageLayout.EMPTY
        val words = ArrayList<RawWord>()
        var page = floatArrayOf(0f, 0f, 0f, 0f)
        walk(root, -1, words) { box -> page = box }
        if (words.isEmpty()) return PageLayout.EMPTY
        val width = (page[2] - page[0]).takeIf { it > 0f } ?: words.maxOf { it.xmax }
        val height = (page[3] - page[1]).takeIf { it > 0f } ?: words.maxOf { it.ymax }
        if (width <= 0f || height <= 0f) return PageLayout.EMPTY
        val text = StringBuilder()
        val marks = ArrayList<PageSpan>()
        var line = Int.MIN_VALUE
        for (word in words) {
            if (text.isNotEmpty()) text.append(if (word.line != line) '\n' else ' ')
            line = word.line
            val start = text.length
            text.append(word.text)
            val left = (word.xmin - page[0]) / width
            val right = (word.xmax - page[0]) / width
            val top = (page[1] + height - word.ymax) / height
            val bottom = (page[1] + height - word.ymin) / height
            marks += PageSpan(start, text.length, left, top, right, bottom)
        }
        return PageLayout(text.toString(), marks, PageLayout.linesOf(text.toString(), marks))
    }

    private data class RawWord(
        val line: Int,
        val xmin: Float,
        val ymin: Float,
        val xmax: Float,
        val ymax: Float,
        val text: String,
    )

    private fun walk(node: Any?, lineId: Int, words: MutableList<RawWord>, page: (FloatArray) -> Unit) {
        if (node !is List<*>) return
        val head = node.firstOrNull() as? String ?: return
        val nums = ArrayList<Float>()
        for (item in node.drop(1)) {
            if (item is Double) nums += item.toFloat() else break
        }
        if (head == "page" && nums.size >= 4) page(floatArrayOf(nums[0], nums[1], nums[2], nums[3]))
        if (head == "word" && nums.size >= 4) {
            val text = node.drop(1).filterIsInstance<String>().firstOrNull().orEmpty()
            if (text.isNotEmpty()) {
                words += RawWord(lineId, nums[0], nums[1], nums[2], nums[3], text)
            }
        }
        val childLine = if (head == "line") words.size else lineId
        for (child in node.drop(1)) {
            if (child is List<*>) walk(child, childLine, words, page)
        }
    }

    private class Reader(val source: String) {
        var index = 0

        fun parse(): Any? {
            skip()
            if (index >= source.length) return null
            return when (source[index]) {
                '(' -> parseList()
                '"' -> parseString()
                else -> parseAtom()
            }
        }

        private fun parseList(): List<Any?> {
            index++
            val out = ArrayList<Any?>()
            while (true) {
                skip()
                if (index >= source.length) break
                if (source[index] == ')') {
                    index++
                    break
                }
                out += parse()
            }
            return out
        }

        private fun parseString(): String {
            index++
            val out = StringBuilder()
            while (index < source.length) {
                val c = source[index++]
                if (c == '"') break
                if (c == '\\' && index < source.length) {
                    out.append(source[index++])
                } else {
                    out.append(c)
                }
            }
            return out.toString()
        }

        private fun parseAtom(): Any {
            val start = index
            while (index < source.length && !source[index].isWhitespace() && source[index] != '(' && source[index] != ')') {
                index++
            }
            val token = source.substring(start, index)
            return token.toDoubleOrNull() ?: token
        }

        private fun skip() {
            while (index < source.length && source[index].isWhitespace()) index++
        }
    }
}
