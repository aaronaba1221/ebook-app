// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Paged layout is the default. A Scroll switch opts into a continuous scroll.
 * The left and right quarters turn a page. The centre toggles chrome.
 * Volume keys do not turn pages; they keep the system volume.
 */
enum class ReaderLayout { PAGED, SCROLL }

object ReaderGestures {
    const val EDGE_FRACTION = 0.25f

    /** Volume keys adjust the volume. They are not a page turn. */
    const val VOLUME_KEYS_TURN_PAGES = false

    enum class Zone { PREVIOUS, CENTER, NEXT }

    fun zone(xFraction: Float): Zone = when {
        xFraction < EDGE_FRACTION -> Zone.PREVIOUS
        xFraction > 1f - EDGE_FRACTION -> Zone.NEXT
        else -> Zone.CENTER
    }
}
