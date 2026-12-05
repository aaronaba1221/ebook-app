// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import java.io.File

/** Pdfium character boxes first. The framework text runs are the same path the free flavor uses. */
internal object FlavorPageText {
    fun embedded(pdf: File, index: Int): PageLayout? {
        val pdfium = runCatching { PdfiumPageText.layout(pdf, index) }.getOrNull()
        if (pdfium != null && pdfium.text.isNotBlank()) {
            // Char boxes are already in page space. Shifting them onto bitmap ink
            // moved every word down the page.
            return pdfium
        }
        return runCatching { PlatformPageText.layout(pdf, index) }.getOrNull()
    }
}
