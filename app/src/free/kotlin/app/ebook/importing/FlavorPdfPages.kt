// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.Bitmap
import java.io.File

/**
 * Free flavor: framework PdfRenderer only.
 * PdfiumAndroid is Apache-2.0 and PDFium is BSD, but the free classpath gate
 * rejects the prebuilt libpdfium.so. Exceptions propagate to the importer.
 */
object FlavorPdfPages {
    fun pageCount(pdf: File): Int = PlatformPdfPages.pageCount(pdf)

    fun render(pdf: File, pageDir: File, isActive: () -> Boolean = { true }): List<File> =
        PlatformPdfPages.render(pdf, pageDir, isActive)

    fun renderRange(
        pdf: File,
        pageDir: File,
        start: Int,
        endExclusive: Int,
        isActive: () -> Boolean = { true },
        onPage: (Int) -> Unit = {},
    ): List<File> = PlatformPdfPages.renderRange(pdf, pageDir, start, endExclusive, isActive, onPage)

    fun renderBitmap(pdf: File, index: Int, targetWidthPx: Int): Bitmap? =
        PlatformPdfPages.renderBitmap(pdf, index, targetWidthPx)

    fun closeOpenDocument() {
        PdfSessions.closeAll()
    }
}
