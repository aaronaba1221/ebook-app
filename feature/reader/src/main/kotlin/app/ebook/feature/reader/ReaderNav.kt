// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * One step of the reader chevrons and swipe.
 * A page turn moves exactly one page. A chapter turn moves one viewport,
 * and changes chapter only at the top or bottom of the current chapter.
 */
object ReaderNav {
    const val SWIPE_PX = 72f
    const val SCROLL_END = -1
    const val TURN_GAP_MS = 250L

    data class Place(val chapter: Int, val scrollY: Int, val fraction: Float)

    /** Exactly one step. A larger [delta] still moves a single page, and the ends do not wrap. */
    fun step(index: Int, count: Int, delta: Int): Int? {
        if (count <= 0 || delta == 0) return null
        val next = index + if (delta > 0) 1 else -1
        return next.takeIf { it in 0 until count }
    }

    fun canPrevious(index: Int): Boolean = index > 0

    fun canNext(index: Int, count: Int): Boolean = count > 0 && index < count - 1

    fun swipeDelta(dx: Float, slop: Float = SWIPE_PX): Int? = when {
        dx <= -slop -> 1
        dx >= slop -> -1
        else -> null
    }

    fun acceptTurn(nowMs: Long, lastMs: Long, gapMs: Long = TURN_GAP_MS): Boolean = nowMs - lastMs >= gapMs

    /**
     * [scrollY] and [viewport] are pixels. [content] is the chapter height.
     * [ReaderNav.SCROLL_END] asks the previous chapter to open on its last viewport.
     */
    fun turn(
        chapter: Int,
        chapterCount: Int,
        scrollY: Int,
        viewport: Int,
        content: Int,
        delta: Int,
    ): Place? {
        if (chapterCount <= 0 || delta == 0) return null
        val forward = delta > 0
        val view = viewport.coerceAtLeast(1)
        val height = content.coerceAtLeast(view)
        val maxScroll = (height - view).coerceAtLeast(0)
        val y = if (scrollY == SCROLL_END) maxScroll else scrollY.coerceIn(0, maxScroll)
        if (forward) {
            if (y + view < maxScroll) {
                val nextY = (y + view).coerceAtMost(maxScroll)
                return Place(chapter, nextY, fraction(nextY, maxScroll))
            }
            val next = step(chapter, chapterCount, 1) ?: return null
            return Place(next, 0, 0f)
        }
        if (y > 0) {
            val nextY = (y - view).coerceAtLeast(0)
            return Place(chapter, nextY, fraction(nextY, maxScroll))
        }
        val previous = step(chapter, chapterCount, -1) ?: return null
        return Place(previous, SCROLL_END, 1f)
    }

    fun canTurn(
        chapter: Int,
        chapterCount: Int,
        scrollY: Int,
        viewport: Int,
        content: Int,
        delta: Int,
    ): Boolean = turn(chapter, chapterCount, scrollY, viewport, content, delta) != null

    /** Where narration should start when a PDF page becomes the current page. */
    fun narrationOffset(textLength: Int, page: Int, pageCount: Int): Int {
        if (textLength <= 0 || pageCount <= 0) return 0
        val safe = page.coerceIn(0, pageCount - 1)
        return (textLength.toLong() * safe / pageCount).toInt().coerceIn(0, textLength)
    }

    private fun fraction(scrollY: Int, maxScroll: Int): Float =
        if (maxScroll <= 0) 0f else (scrollY.toFloat() / maxScroll).coerceIn(0f, 1f)
}
