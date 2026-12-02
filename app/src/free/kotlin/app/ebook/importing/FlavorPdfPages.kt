// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import java.io.File

/** Free flavor: framework PdfRenderer only. Pdfium is not on this classpath. Exceptions propagate. */
object FlavorPdfPages {
    fun render(pdf: File, pageDir: File): List<File> = PlatformPdfPages.render(pdf, pageDir)
}
