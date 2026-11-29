// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.flavor

import app.ebook.notices.Notice
import app.ebook.notices.PackagedLicenses

/** Free (F-Droid) flavor: no proprietary components, no PDFium (PDFs go PdfRenderer -> OCR). */
object FlavorNotices {
    @Suppress("UNUSED_PARAMETER")
    fun entries(licenseText: String, packaged: PackagedLicenses): List<Notice> = emptyList()
}
