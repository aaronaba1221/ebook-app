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
import app.ebook.core.formats.PdfImportPlan
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
    fun pageCount(pdf: File): Int = PdfRenderGate.call(pdf) { pageCountNow(pdf) }

    internal fun pageCountNow(pdf: File): Int = open(pdf).use { renderer ->
        PdfRenderTrace.last = "framework:${renderer.pageCount} bytes=${pdf.length()}"
        renderer.pageCount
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
    ): List<File> = PdfRenderGate.call(pdf) {
        renderRangeNow(pdf, pageDir, start, endExclusive, isActive, onPage)
    }

    internal fun renderRangeNow(
        pdf: File,
        pageDir: File,
        start: Int,
        endExclusive: Int,
        isActive: () -> Boolean = { true },
        onPage: (Int) -> Unit = {},
    ): List<File> {
        pageDir.mkdirs()
        return open(pdf).use { renderer ->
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

    /** One page at the width the screen asked for. The bitmap is not written to disk. */
    fun renderBitmap(pdf: File, index: Int, targetWidthPx: Int): Bitmap? =
        PdfRenderGate.call(pdf) { renderBitmapNow(pdf, index, targetWidthPx) }

    internal fun renderBitmapNow(pdf: File, index: Int, targetWidthPx: Int): Bitmap? {
        return if (index < 0) {
            null
        } else {
            open(pdf).use { renderer ->
                if (index >= renderer.pageCount) {
                    null
                } else {
                    renderer.openPage(index).use { page ->
                        val size = pdfScreenSize(page.width, page.height, targetWidthPx)
                        val bitmap = try {
                            Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
                        } catch (error: OutOfMemoryError) {
                            PdfBitmapCache.evictAll()
                            PdfRenderTrace.last = "oom:${error.message}"
                            null
                        }
                        if (bitmap != null) {
                            bitmap.eraseColor(Color.WHITE)
                            val matrix = Matrix()
                            val scale = pdfFitScales(page.width, page.height, bitmap.width, bitmap.height)
                            matrix.setScale(scale.first, scale.second)
                            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                        bitmap
                    }
                }
            }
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

/** Bitmap size for the reader. Caps at the screen width and at 1600px so a page cannot exhaust memory. */
internal fun pdfScreenSize(widthPt: Int, heightPt: Int, targetWidthPx: Int, maxLongSide: Int = 1600): Pair<Int, Int> {
    val width = widthPt.coerceAtLeast(1).toFloat()
    val height = heightPt.coerceAtLeast(1).toFloat()
    val scale = min(
        targetWidthPx.coerceAtLeast(1) / width,
        maxLongSide.toFloat() / max(width, height),
    ).coerceAtMost(2f)
    return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
}

/** Scale that maps a page's point size onto the bitmap. Identity is not enough on API 34. */
internal fun pdfFitScales(pageWidth: Int, pageHeight: Int, bitmapWidth: Int, bitmapHeight: Int): Pair<Float, Float> {
    val width = pageWidth.coerceAtLeast(1).toFloat()
    val height = pageHeight.coerceAtLeast(1).toFloat()
    return bitmapWidth / width to bitmapHeight / height
}

/**
 * One thread per PDF. A call that makes no progress for 60 seconds is abandoned:
 * later calls open a new renderer instead of waiting on the stuck native draw.
 */
internal object PdfRenderGate {
    private val threads = ConcurrentHashMap<String, ExecutorService>()

    fun <T> call(pdf: File, timeoutMs: Long = PdfImportPlan.WATCHDOG_MS, block: () -> T): T {
        val key = pdf.absolutePath
        val exec = threads.computeIfAbsent(key) { Executors.newSingleThreadExecutor() }
        val future = exec.submit<T> { block() }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (timedOut: TimeoutException) {
            future.cancel(true)
            threads.remove(key, exec)
            exec.shutdownNow()
            PdfRenderTrace.last = "stalled:${pdf.length()}"
            throw IllegalStateException("This PDF made no progress for 60 seconds.")
        } catch (failed: ExecutionException) {
            throw failed.cause ?: failed
        }
    }
}

/**
 * A few screen-sized pages. Entries are dropped, not recycled, because the
 * reader may still be drawing the bitmap that just left the cache.
 */
internal object PdfBitmapCache {
    private const val MAX = 5
    private val lock = Any()
    private val map = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > MAX
    }

    fun get(key: String): Bitmap? = synchronized(lock) {
        val hit = map[key] ?: return null
        if (hit.isRecycled) {
            map.remove(key)
            null
        } else {
            hit
        }
    }

    fun put(key: String, bitmap: Bitmap) = synchronized(lock) {
        if (!bitmap.isRecycled) map[key] = bitmap
    }

    fun evictAll() = synchronized(lock) { map.clear() }
}

internal fun writePdfPng(pageDir: File, index: Int, bitmap: Bitmap): File {
    val out = File(pageDir, "page-%04d.png".format(index + 1))
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    bitmap.recycle()
    return out
}
