// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import java.io.File

/** Free flavor: framework text runs on API 35, otherwise the caller OCRs. No Pdfium. */
internal object FlavorPageText {
    fun embedded(pdf: File, index: Int): PageLayout? =
        runCatching { PlatformPageText.layout(pdf, index) }.getOrNull()
}
