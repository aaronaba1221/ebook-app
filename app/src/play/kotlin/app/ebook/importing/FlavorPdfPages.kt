// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.Color
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File

/**
 * Play flavor draws with Pdfium first. The framework renderer misses some PDFs
 * and reports no pages; that empty list is what the reader shows as "no pages yet."
 */
object FlavorPdfPages {
    fun render(pdf: File, pageDir: File, isActive: () -> Boolean = { true }): List<File> {
        val pdfium = try {
            renderPdfium(pdf, pageDir, isActive)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PdfRenderTrace.last = "pdfium-failed:${error.javaClass.simpleName}:${error.message}"
            pageDir.listFiles()?.forEach { file -> if (file.isFile) file.delete() }
            emptyList()
        }
        if (pdfium.isNotEmpty()) return pdfium
        pageDir.listFiles()?.forEach { file -> if (file.isFile) file.delete() }
        return PlatformPdfPages.render(pdf, pageDir, isActive)
    }

    private fun renderPdfium(pdf: File, pageDir: File, isActive: () -> Boolean): List<File> {
        pageDir.mkdirs()
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val document = try {
            PdfiumCore().newDocument(fd)
        } catch (error: Exception) {
            runCatching { fd.close() }
            throw error
        }
        return try {
            val count = document.getPageCount()
            PdfRenderTrace.last = "pdfium:$count"
            if (count <= 0) return emptyList()
            val written = ArrayList<File>(count)
            for (index in 0 until count) {
                if (!isActive()) throw kotlinx.coroutines.CancellationException("PDF render cancelled")
                val page = document.openPage(index) ?: throw java.io.IOException("Pdfium could not open page ${index + 1}.")
                page.use { drawn ->
                    val size = pdfPixelSize(drawn.getPageWidthPoint(), drawn.getPageHeightPoint())
                    val bitmap = createBitmap(size.first, size.second)
                    bitmap.eraseColor(Color.WHITE)
                    drawn.renderPageBitmap(
                        bitmap,
                        0,
                        0,
                        size.first,
                        size.second,
                        true,
                        false,
                        Color.WHITE,
                        Color.WHITE,
                    )
                    written += writePdfPng(pageDir, index, bitmap)
                }
            }
            return written
        } finally {
            runCatching { document.close() }
            runCatching { fd.close() }
        }
    }
}
