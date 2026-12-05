// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.os.ParcelFileDescriptor
import app.ebook.core.formats.EmbeddedTextIndex
import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PageSpan
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File

/**
 * Play flavor. Each character box is [PdfTextPage.textPageGetCharBox], which is
 * PDFium `FPDFText_GetCharBox`: left/right/bottom/top in page user space, origin
 * at the bottom left. [PageLayout.pdfUserBox] maps that with
 * `fy = (pageHeight - top) / pageHeight`, using the same point size the renderer uses.
 */
internal object PdfiumPageText {
    fun layout(pdf: File, index: Int): PageLayout? = PdfRenderGate.call(pdf) {
        if (index < 0) return@call null
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val document = try {
            PdfiumCore().newDocument(fd)
        } catch (error: Exception) {
            runCatching { fd.close() }
            throw error
        }
        try {
            if (index >= document.getPageCount()) return@call null
            val page = document.openPage(index) ?: return@call null
            page.use { drawn ->
                val width = drawn.getPageWidthPoint().toFloat()
                val height = drawn.getPageHeightPoint().toFloat()
                drawn.openTextPage().use { text ->
                    val count = text.textPageCountChars()
                    if (count <= 0) return@call null
                    val raw = text.textPageGetText(0, count) ?: return@call null
                    if (raw.isBlank()) return@call null
                    val indexed = EmbeddedTextIndex.clean(raw)
                    if (indexed.text.isBlank()) return@call null
                    val rawBoxes = ArrayList<PageSpan?>(raw.length)
                    for (at in raw.indices) {
                        val rect = runCatching { text.textPageGetCharBox(at) }.getOrNull()
                        rawBoxes += if (rect == null) {
                            null
                        } else {
                            PageLayout.pdfUserBox(rect.left, rect.right, rect.bottom, rect.top, width, height)
                        }
                    }
                    val cleaned = indexed.rawIndex.map { rawAt -> rawBoxes.getOrNull(rawAt) }
                    PageLayout.fromCharBoxes(indexed.text, cleaned)
                }
            }
        } finally {
            runCatching { document.close() }
            runCatching { fd.close() }
        }
    }
}
