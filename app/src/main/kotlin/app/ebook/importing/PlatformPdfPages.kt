// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/** Framework PDF raster used by the free flavor, and as the play flavor's fallback. API 21. */
internal object PlatformPdfPages {
    fun render(pdf: File, pageDir: File): List<File> {
        pageDir.mkdirs()
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            PdfRenderer(fd).use { renderer ->
                PdfRenderTrace.last = "framework:${renderer.pageCount}"
                if (renderer.pageCount <= 0) return emptyList()
                List(renderer.pageCount) { index ->
                    renderer.openPage(index).use { page ->
                        val size = pdfPixelSize(page.width, page.height)
                        val bitmap = createBitmap(size.first, size.second)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        writePdfPng(pageDir, index, bitmap)
                    }
                }
            }
        } finally {
            runCatching { fd.close() }
        }
    }
}

internal fun pdfPixelSize(widthPt: Int, heightPt: Int): Pair<Int, Int> {
    val longSide = max(widthPt, heightPt).coerceAtLeast(1)
    val scale = min(2f, 2000f / longSide)
    val width = max(1, (widthPt * scale).toInt())
    val height = max(1, (heightPt * scale).toInt())
    return width to height
}

internal fun writePdfPng(pageDir: File, index: Int, bitmap: Bitmap): File {
    val out = File(pageDir, "page-%04d.png".format(index + 1))
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    bitmap.recycle()
    return out
}
