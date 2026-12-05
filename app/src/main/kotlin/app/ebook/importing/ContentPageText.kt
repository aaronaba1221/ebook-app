// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.util.Log
import app.ebook.core.formats.PageExtractLog
import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PdfContentText
import java.io.File

/**
 * Word boxes from the PDF content stream. Used by the free flavor, which has
 * no Pdfium, and as the fallback when Pdfium returns nothing. The framework
 * glyph matrix sits about 28pt high, and the ink-band fit never moved it:
 * the alignment bitmap starts transparent black, so every row counted as ink
 * and snap was skipped (`ink=1`).
 */
internal object ContentPageText {
    fun layout(pdf: File, index: Int): PageLayout? {
        val extract = runCatching { PdfContentText.layout(pdf.readBytes(), index) }.getOrNull() ?: return null
        if (extract.layout.text.isBlank() || extract.layout.words.isEmpty()) return null
        PageExtractLog.source = "content-stream"
        PageExtractLog.media = extract.media
        PageExtractLog.crop = extract.crop
        PageExtractLog.pageHeight = extract.pageHeight
        PageExtractLog.inkBands = 0
        PageExtractLog.noteLayout(extract.layout)
        Log.i(
            "EbookTts",
            "pdf-text page=$index src=content-stream crop=${extract.crop} media=${extract.media} " +
                "words=${extract.layout.words.size} lines=${extract.layout.lines.size} " +
                "tops=${PageExtractLog.lineTops} pageH=${extract.pageHeight}",
        )
        return extract.layout
    }
}
