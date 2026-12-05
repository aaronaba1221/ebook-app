// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * Fixed-layout narration is one page at a time. The mapping from page text to
 * the character offset that resume stores is pure, so it can be tested without
 * a renderer or an OCR engine.
 */
object PdfPageSpeech {
    const val EMPTY_MESSAGE = "This page has no readable text."

    data class Cue(val page: Int, val text: String, val message: String?)

    fun textAt(pages: List<String>, index: Int): String {
        if (pages.isEmpty() || index !in pages.indices) return ""
        return pages[index].trim()
    }

    /** Where this page starts in the joined page text. Resume stores that offset. */
    fun offsetOf(pages: List<String>, index: Int): Int {
        if (pages.isEmpty() || index <= 0) return 0
        var at = 0
        for (i in 0 until index.coerceAtMost(pages.size)) {
            at += pages[i].length + 1
        }
        return at
    }

    fun pageAt(pages: List<String>, charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        var at = 0
        for (i in pages.indices) {
            val end = at + pages[i].length
            if (charOffset < end || i == pages.lastIndex) return i
            at = end + 1
        }
        return pages.lastIndex
    }

    fun nextPage(index: Int, count: Int): Int? = if (index >= 0 && index + 1 < count) index + 1 else null

    /**
     * The next page that has text, starting at [start]. Blank pages are skipped.
     * [Cue.message] is set when at least one blank page was passed. Null means the
     * book has no further readable page.
     */
    fun nextReadable(pages: List<String>, start: Int): Cue? {
        if (pages.isEmpty() || start >= pages.size) return null
        var skipped = 0
        for (index in start.coerceAtLeast(0) until pages.size) {
            val text = textAt(pages, index)
            if (text.isNotBlank()) {
                return Cue(index, text, if (skipped > 0) EMPTY_MESSAGE else null)
            }
            skipped++
        }
        return null
    }

    /** What Play should speak from this page onward. */
    fun play(pages: List<String>, index: Int): Cue {
        return nextReadable(pages, index) ?: Cue(
            index.coerceAtLeast(0),
            "",
            EMPTY_MESSAGE,
        )
    }

    /** The page narration should open after the current one finishes. */
    fun afterPage(pages: List<String>, index: Int): Cue? = nextReadable(pages, index + 1)

    /**
     * A tap in the middle of a page has not finished it. Auto-turn only when
     * the playhead is in the last stretch of that page's own text.
     */
    fun reachedEnd(offset: Int, pageLength: Int): Boolean {
        if (pageLength <= 1 || offset < 0) return false
        val tail = (pageLength / 8).coerceAtLeast(64)
        return offset >= pageLength - tail
    }
}
