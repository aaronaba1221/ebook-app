// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Paged layout is the default. A Scroll switch opts into a continuous scroll.
 * A tap does not turn the page. Arrows and swipes do.
 * Volume keys do not turn pages; they keep the system volume.
 */
enum class ReaderLayout { PAGED, SCROLL }

object ReaderGestures {
    /** Volume keys adjust the volume. They are not a page turn. */
    const val VOLUME_KEYS_TURN_PAGES = false

    /** A tap while reading does not turn the page. */
    const val TAP_TURNS_PAGE = false
}
