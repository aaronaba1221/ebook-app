// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * A PDF is openable after the first screen of pages, not after every page has
 * been written to a PNG. Later pages are drawn when the reader turns to them.
 */
object PdfImportPlan {
    const val FIRST_PAGES = 3
    const val WATCHDOG_MS = 60_000L

    fun openableCount(total: Int): Int = minOf(FIRST_PAGES, total.coerceAtLeast(0))

    fun label(done: Int, total: Int): String = "Importing $done/$total"

    fun stalled(lastProgressMs: Long, nowMs: Long): Boolean = nowMs - lastProgressMs >= WATCHDOG_MS
}
