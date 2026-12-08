// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/** Clears the in-memory chapter and HTML caches. Disk copies stay until the book is deleted. */
object FormatCaches {
    fun clear() {
        ChapterPrep.clearMemory()
        HtmlInliner.clearMemory()
    }
}
