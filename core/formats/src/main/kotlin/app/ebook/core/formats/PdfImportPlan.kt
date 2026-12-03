// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * A PDF is openable once its page count is known. No page is rendered or
 * OCR'd on the import path. The reader draws a page when it is shown.
 */
object PdfImportPlan {
    const val WATCHDOG_MS = 60_000L
    const val COPY_BUFFER = 1024 * 1024

    /** Text extraction during import is limited to small files. Larger PDFs open from the catalog alone. */
    const val INLINE_TEXT_BYTES = 1_500_000L

    fun openable(pageCount: Int): Boolean = pageCount > 0

    fun copyLabel(copied: Long, total: Long): String {
        val done = unit(copied)
        return if (total > 0L) "Copying $done/${unit(total)}" else "Copying $done"
    }

    fun busy(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        return message.startsWith("Copying") || message.startsWith("Importing") || message.startsWith("Reading")
    }

    fun stalled(lastProgressMs: Long, nowMs: Long): Boolean = nowMs - lastProgressMs >= WATCHDOG_MS

    private fun unit(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return if (safe < 1024L * 1024L) "${safe / 1024L} KB" else "${safe / (1024L * 1024L)} MB"
    }
}
