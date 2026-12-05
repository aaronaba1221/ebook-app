// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import java.io.File

/** Free flavor: content-stream positions, then framework text runs. No Pdfium. */
internal object FlavorPageText {
    fun embedded(pdf: File, index: Int): PageLayout? {
        ContentPageText.layout(pdf, index)?.let { return it }
        android.util.Log.i("EbookTts", "pdf-text page=$index src=pdfium-skipped reason=free-flavor")
        app.ebook.core.formats.PageExtractLog.source = "pdfium-skipped:free-flavor"
        return runCatching { PlatformPageText.layout(pdf, index) }.getOrNull()
    }
}
