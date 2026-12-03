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

    /** What Play should speak for this page, or a message when the page has no text. */
    fun play(pages: List<String>, index: Int): Cue {
        val page = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val text = textAt(pages, page)
        return if (text.isBlank()) Cue(page, "", EMPTY_MESSAGE) else Cue(page, text, null)
    }

    /** The page narration should open after the current one finishes. */
    fun afterPage(pages: List<String>, index: Int): Cue? {
        val next = nextPage(index, pages.size) ?: return null
        return play(pages, next)
    }
}
