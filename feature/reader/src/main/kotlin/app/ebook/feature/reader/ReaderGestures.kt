// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Scroll is the default for reflowable text. Paged is what the reader uses when
 * the reader, or a saved choice, asks for pages. A tap does not turn the page.
 * Volume keys do not turn pages; they keep the system volume.
 */
enum class ReaderLayout { PAGED, SCROLL }

object ReadingMode {
    /** Book choice, then a global choice, otherwise Scroll for text and pages for fixed books. */
    fun opening(readsAsText: Boolean, bookChoice: String?, globalChoice: String?): ReaderLayout {
        fun named(value: String?) = when (value) {
            ReaderLayout.PAGED.name -> ReaderLayout.PAGED
            ReaderLayout.SCROLL.name -> ReaderLayout.SCROLL
            else -> null
        }
        return named(bookChoice) ?: named(globalChoice) ?: if (readsAsText) ReaderLayout.SCROLL else ReaderLayout.PAGED
    }
}

object ReaderGestures {
    /** Volume keys adjust the volume. They are not a page turn. */
    const val VOLUME_KEYS_TURN_PAGES = false

    /** A tap while reading does not turn the page. */
    const val TAP_TURNS_PAGE = false
}
