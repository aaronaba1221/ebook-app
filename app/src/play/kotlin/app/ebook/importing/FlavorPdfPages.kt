// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.Bitmap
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
    fun pageCount(pdf: File): Int = PdfRenderGate.call(pdf) {
        try {
            pdfiumPageCount(pdf)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: InterruptedException) {
            throw InterruptedException("PDF page count cancelled")
        } catch (_: Exception) {
            PlatformPdfPages.pageCountNow(pdf)
        }
    }

    fun render(pdf: File, pageDir: File, isActive: () -> Boolean = { true }): List<File> {
        val count = pageCount(pdf)
        return renderRange(pdf, pageDir, 0, count, isActive)
    }

    fun renderRange(
        pdf: File,
        pageDir: File,
        start: Int,
        endExclusive: Int,
        isActive: () -> Boolean = { true },
        onPage: (Int) -> Unit = {},
    ): List<File> = PdfRenderGate.call(pdf) {
        val pdfium = try {
            renderPdfium(pdf, pageDir, isActive, start, endExclusive, onPage)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PdfRenderTrace.last = "pdfium-failed:${error.javaClass.simpleName}:${error.message}"
            emptyList()
        }
        if (pdfium.isNotEmpty() || endExclusive <= start) {
            pdfium
        } else {
            PlatformPdfPages.renderRangeNow(pdf, pageDir, start, endExclusive, isActive, onPage)
        }
    }

    fun renderBitmap(pdf: File, index: Int, targetWidthPx: Int): Bitmap? = PdfRenderGate.call(pdf) {
        val drawn = try {
            renderPdfiumBitmap(pdf, index, targetWidthPx)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PdfRenderTrace.last = "pdfium-failed:${error.javaClass.simpleName}:${error.message}"
            null
        }
        drawn ?: PlatformPdfPages.renderBitmapNow(pdf, index, targetWidthPx)
    }

    fun closeOpenDocument() {
        PdfSessions.closeAll()
    }

    private fun pdfiumPageCount(pdf: File): Int {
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
            count
        } finally {
            runCatching { document.close() }
            runCatching { fd.close() }
        }
    }

    private fun renderPdfium(
        pdf: File,
        pageDir: File,
        isActive: () -> Boolean,
        start: Int,
        endExclusive: Int,
        onPage: (Int) -> Unit,
    ): List<File> {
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
            val last = minOf(endExclusive, count)
            if (start >= last) return emptyList()
            val written = ArrayList<File>(last - start)
            for (index in start until last) {
                if (!isActive()) throw kotlinx.coroutines.CancellationException("PDF render cancelled")
                val page = document.openPage(index) ?: throw java.io.IOException("Pdfium could not open page ${index + 1}.")
                page.use { drawn ->
                    val size = pdfPixelSize(drawn.getPageWidthPoint(), drawn.getPageHeightPoint())
                    val bitmap = createBitmap(size.first, size.second, android.graphics.Bitmap.Config.ARGB_8888)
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
                onPage(index + 1)
            }
            written
        } finally {
            runCatching { document.close() }
            runCatching { fd.close() }
        }
    }

    private fun renderPdfiumBitmap(pdf: File, index: Int, targetWidthPx: Int): Bitmap? {
        if (index < 0) return null
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        val document = try {
            PdfiumCore().newDocument(fd)
        } catch (error: Exception) {
            runCatching { fd.close() }
            throw error
        }
        return try {
            if (index >= document.getPageCount()) return null
            val page = document.openPage(index) ?: return null
            page.use { drawn ->
                val size = pdfScreenSize(drawn.getPageWidthPoint(), drawn.getPageHeightPoint(), targetWidthPx)
                val bitmap = try {
                    createBitmap(size.first, size.second, android.graphics.Bitmap.Config.ARGB_8888)
                } catch (error: OutOfMemoryError) {
                    PdfBitmapCache.evictAll()
                    return null
                }
                bitmap.eraseColor(Color.WHITE)
                drawn.renderPageBitmap(bitmap, 0, 0, size.first, size.second, true, false, Color.WHITE, Color.WHITE)
                bitmap
            }
        } finally {
            runCatching { document.close() }
            runCatching { fd.close() }
        }
    }
}
