// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.core.model.NarrationSource

/**
 * Where a fixed page starts speaking.
 * A word tap keeps its offset. Only the Play button on a page that was just
 * turned starts at the top of that page.
 */
object PdfSpeakOffset {
    fun chars(source: NarrationSource?, fromStart: Boolean, freshPage: Boolean, onPage: Int?): Int? = when {
        source == NarrationSource.TAP_WORD -> onPage
        fromStart && source == NarrationSource.PLAY_BUTTON && freshPage -> 0
        fromStart -> onPage ?: 0
        else -> onPage?.takeIf { it > 0 }
    }
}
