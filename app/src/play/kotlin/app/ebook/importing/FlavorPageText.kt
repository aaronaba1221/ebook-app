// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import java.io.File

/** Pdfium character boxes first. The framework text runs are the same path the free flavor uses. */
internal object FlavorPageText {
    fun embedded(pdf: File, index: Int): PageLayout? {
        val pdfium = runCatching { PdfiumPageText.layout(pdf, index) }
        val laid = pdfium.getOrNull()
        if (laid != null && laid.text.isNotBlank()) {
            app.ebook.core.formats.PageExtractLog.source = "pdfium-charbox"
            val first = laid.words.minByOrNull { it.start }
            app.ebook.core.formats.PageExtractLog.rawTop = first?.top ?: Float.NaN
            android.util.Log.i(
                "EbookTts",
                "pdf-text page=$index src=pdfium-charbox words=${laid.words.size} firstTop=${first?.top}",
            )
            return laid
        }
        val reason = pdfium.exceptionOrNull()?.let { error ->
            "${error.javaClass.simpleName}:${error.message}"
        } ?: "empty"
        android.util.Log.i("EbookTts", "pdf-text page=$index src=pdfium-skipped reason=$reason")
        app.ebook.core.formats.PageExtractLog.source = "pdfium-skipped:$reason"
        ContentPageText.layout(pdf, index)?.let { return it }
        return runCatching { PlatformPageText.layout(pdf, index) }.getOrNull()
    }
}
