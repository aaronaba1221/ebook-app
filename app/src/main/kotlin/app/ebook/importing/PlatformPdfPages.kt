// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Framework PDF raster used by the free flavor, and as the play flavor's fallback.
 *
 * On API 34 and below a null transform draws the page at 1:1 from the origin, so a
 * bitmap that is not the page's point size clips or looks empty. The matrix below
 * maps the whole page onto the bitmap. API 35 fits when the matrix is null; passing
 * one is still correct.
 */
internal object PlatformPdfPages {
    private val lock = Any()

    fun pageCount(pdf: File): Int = synchronized(lock) {
        open(pdf).use { renderer ->
            PdfRenderTrace.last = "framework:${renderer.pageCount} bytes=${pdf.length()}"
            renderer.pageCount
        }
    }

    fun render(
        pdf: File,
        pageDir: File,
        isActive: () -> Boolean = { true },
        onPage: (Int) -> Unit = {},
    ): List<File> {
        val count = pageCount(pdf)
        return renderRange(pdf, pageDir, 0, count, isActive, onPage)
    }

    fun renderRange(
        pdf: File,
        pageDir: File,
        start: Int,
        endExclusive: Int,
        isActive: () -> Boolean = { true },
        onPage: (Int) -> Unit = {},
    ): List<File> = synchronized(lock) {
        pageDir.mkdirs()
        open(pdf).use { renderer ->
            val last = minOf(endExclusive, renderer.pageCount)
            val written = ArrayList<File>((last - start).coerceAtLeast(0))
            for (index in start until last) {
                if (!isActive()) throw CancellationException("PDF render cancelled")
                renderer.openPage(index).use { page ->
                    val size = pdfPixelSize(page.width, page.height)
                    val bitmap = Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = Matrix()
                    val scale = pdfFitScales(page.width, page.height, bitmap.width, bitmap.height)
                    matrix.setScale(scale.first, scale.second)
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    written += writePdfPng(pageDir, index, bitmap)
                }
                onPage(index + 1)
            }
            PdfRenderTrace.last = "framework:${renderer.pageCount} drawn=${written.size} bytes=${pdf.length()}"
            written
        }
    }

    private fun open(pdf: File): PdfRenderer {
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET)
        return PdfRenderer(fd)
    }
}

internal fun pdfPixelSize(widthPt: Int, heightPt: Int, maxLongSide: Int = 2000): Pair<Int, Int> {
    val longSide = max(widthPt, heightPt).coerceAtLeast(1)
    val scale = min(2f, maxLongSide.toFloat() / longSide)
    val width = max(1, (widthPt.coerceAtLeast(1) * scale).toInt())
    val height = max(1, (heightPt.coerceAtLeast(1) * scale).toInt())
    return width to height
}

/** Scale that maps a page's point size onto the bitmap. Identity is not enough on API 34. */
internal fun pdfFitScales(pageWidth: Int, pageHeight: Int, bitmapWidth: Int, bitmapHeight: Int): Pair<Float, Float> {
    val width = pageWidth.coerceAtLeast(1).toFloat()
    val height = pageHeight.coerceAtLeast(1).toFloat()
    return bitmapWidth / width to bitmapHeight / height
}

internal fun writePdfPng(pageDir: File, index: Int, bitmap: Bitmap): File {
    val out = File(pageDir, "page-%04d.png".format(index + 1))
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    bitmap.recycle()
    return out
}
