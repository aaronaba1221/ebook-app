// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/**
 * Where speech is, including after the activity is gone. The service updates
 * the offset as sentences finish. A new activity reads it so the page follows
 * the voice instead of opening at the top.
 */
object LivePlace {
    data class Mark(val bookId: String, val href: String, val charOffset: Int)

    @Volatile
    var mark: Mark? = null
        private set

    /** The page the reader is showing. Does not move the spoken offset backward. */
    fun noteHref(bookId: String, href: String) {
        if (bookId.isBlank() || href.isBlank()) return
        val current = mark
        mark = if (current?.bookId == bookId) current.copy(href = href) else Mark(bookId, href, current?.charOffset ?: 0)
    }

    /** The service advanced. Keeps the href the reader last reported. */
    fun remember(bookId: String, href: String, charOffset: Int) {
        if (bookId.isBlank()) return
        val current = mark?.takeIf { it.bookId == bookId }
        val keptHref = href.ifBlank { current?.href.orEmpty() }
        mark = Mark(bookId, keptHref, charOffset.coerceAtLeast(0))
    }

    fun clear() {
        mark = null
    }
}
