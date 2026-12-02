// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/** The chapter playback should open after the current one finishes, or null at the end of the book. */
object ChapterAdvance {
    fun next(index: Int, count: Int): Int? = if (index >= 0 && index + 1 < count) index + 1 else null
}
