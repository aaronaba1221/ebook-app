// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.BookFormat
import app.ebook.core.model.Locator
import app.ebook.core.model.isFixedPage
import app.ebook.core.model.placeMediaType

/** The locator a manual turn lands on. [scrollY] may be [ReaderNav.SCROLL_END]. */
fun turnedLocator(
    format: BookFormat,
    chapter: Int,
    scrollY: Int,
    fraction: Float,
    charOffset: Int,
    zoom: Float,
): Locator {
    val progression = fraction.toDouble().coerceIn(0.0, 1.0)
    if (format.isFixedPage()) {
        return Locator.fixed(
            pageIndex = chapter,
            inPageOffset = charOffset,
            mediaType = format.placeMediaType(),
            zoom = zoom,
            scrollY = scrollY.coerceAtLeast(0),
        )
    }
    return Locator.reflow(
        href = Locator.chapterHref(chapter),
        progression = progression,
        extras = mapOf(
            Locator.SCROLL_Y to scrollY.toString(),
            Locator.CHAR_OFFSET to charOffset.coerceAtLeast(0).toString(),
            Locator.SENTENCE_INDEX to "0",
            Locator.ZOOM to zoom.coerceIn(1f, 4f).toString(),
        ),
    )
}
