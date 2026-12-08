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
import app.ebook.core.formats.PdfEmbeddedImage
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

    internal fun pageCountNow(pdf: File): Int = PdfSessions.withRenderer(pdf) { renderer ->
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
        return PdfSessions.withRenderer(pdf) { renderer ->
            val last = minOf(endExclusive, renderer.pageCount)
            val written = ArrayList<File>((last - start).coerceAtLeast(0))
            for (index in start until last) {
                if (!isActive()) throw CancellationException("PDF render cancelled")
                renderer.openPage(index).use { page ->
                    val size = pdfPixelSize(page.width, page.height)
                    val bitmap = pdfRenderBitmap(size.first, size.second)
                    val matrix = Matrix()
                    val scale = pdfFitScales(page.width, page.height, bitmap.width, bitmap.height)
                    matrix.setScale(scale.first, scale.second)
                    renderPdfPage(page, bitmap, matrix)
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
            PdfSessions.withRenderer(pdf) { renderer ->
                if (index >= renderer.pageCount) {
                    null
                } else {
                    renderer.openPage(index).use { page ->
                        val size = pdfScreenSize(page.width, page.height, targetWidthPx)
                        val bitmap = try {
                            RenderedBitmapPool.take(size.first, size.second, Bitmap.Config.ARGB_8888)
                        } catch (error: OutOfMemoryError) {
                            PdfBitmapCache.evictAll()
                            PdfRenderTrace.last = "oom:${error.message}"
                            null
                        }
                        if (bitmap != null) {
                            val matrix = Matrix()
                            val scale = pdfFitScales(page.width, page.height, bitmap.width, bitmap.height)
                            matrix.setScale(scale.first, scale.second)
                            renderPdfPage(page, bitmap, matrix)
                            PdfRenderTrace.last = "framework:page=$index ${bitmap.width}x${bitmap.height} ink=${pdfInk(bitmap)}"
                        }
                        bitmap?.let { shrinkForDisplay(it) }
                    }
                }
            }
        }
    }
}

internal object PdfSessions {
    private val lock = Any()
    private val open = HashMap<String, Pair<PdfRenderer, ParcelFileDescriptor>>()

    fun <T> withRenderer(pdf: File, block: (PdfRenderer) -> T): T {
        val key = pdf.absolutePath
        val renderer = synchronized(lock) {
            val existing = open[key]
            if (existing != null) {
                existing.first
            } else {
                val created = openRenderer(pdf)
                open[key] = created
                created.first
            }
        }
        return synchronized(renderer) { block(renderer) }
    }

    fun close(path: String) {
        val held = synchronized(lock) { open.remove(path) } ?: return
        runCatching { held.first.close() }
        runCatching { held.second.close() }
    }

    fun closeAll() {
        val held = synchronized(lock) {
            val copy = open.values.toList()
            open.clear()
            copy
        }
        held.forEach { (renderer, fd) ->
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
    }

    private fun openRenderer(pdf: File): Pair<PdfRenderer, ParcelFileDescriptor> {
        val fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
        Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET)
        return PdfRenderer(fd) to fd
    }
}

/**
 * Bitmap PdfRenderer will accept. Android 15+ rejects RGB_565 and HARDWARE with
 * IllegalArgumentException "Unsupported pixel format", and it also rejects an immutable bitmap.
 */
internal fun pdfRenderBitmap(width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val paintable = if (bitmap.config == Bitmap.Config.ARGB_8888 && bitmap.isMutable && bitmap.config != Bitmap.Config.HARDWARE) {
        bitmap
    } else {
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (!bitmap.isRecycled && copy !== bitmap) bitmap.recycle()
        copy
    }
    paintable.eraseColor(Color.WHITE)
    return paintable
}

internal fun renderPdfPage(page: PdfRenderer.Page, bitmap: Bitmap, matrix: Matrix) {
    if (bitmap.config != Bitmap.Config.ARGB_8888 || !bitmap.isMutable || bitmap.config == Bitmap.Config.HARDWARE) {
        throw IllegalArgumentException("PDF pages must be drawn into a mutable ARGB_8888 bitmap")
    }
    try {
        page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    } catch (error: IllegalArgumentException) {
        val fresh = pdfRenderBitmap(bitmap.width, bitmap.height)
        page.render(fresh, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val pixels = IntArray(fresh.width * fresh.height)
        fresh.getPixels(pixels, 0, fresh.width, 0, 0, fresh.width, fresh.height)
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        fresh.recycle()
    }
}

/** The screen cache does not need the ARGB buffer PdfRenderer required. */
internal fun shrinkForDisplay(bitmap: Bitmap): Bitmap {
    if (bitmap.config == Bitmap.Config.RGB_565 || bitmap.isRecycled) return bitmap
    val copy = bitmap.copy(Bitmap.Config.RGB_565, false) ?: return bitmap
    if (copy !== bitmap && !bitmap.isRecycled) bitmap.recycle()
    return copy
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
            PdfSessions.close(key)
            PdfRenderTrace.last = "stalled:${pdf.length()}"
            throw IllegalStateException("This PDF made no progress for 60 seconds.")
        } catch (failed: ExecutionException) {
            throw failed.cause ?: failed
        }
    }
}

/**
 * Screen-sized pages, capped by a fraction of the memory class.
 * Evicted bitmaps go back to [RenderedBitmapPool] or are recycled.
 * The reader checks [Bitmap.isRecycled] before drawing.
 */
internal object PdfBitmapCache {
    private val lru = app.ebook.core.formats.cache.ByteBudgetLru<Bitmap>(
        maxBytes = app.ebook.core.formats.cache.PageCacheBudget.bytes(128),
        sizeOf = { bitmap -> if (bitmap.isRecycled) 0L else bitmap.allocationByteCount.toLong() },
        onEvict = { _, bitmap -> RenderedBitmapPool.offer(bitmap) },
    )

    fun setBudget(bytes: Long) {
        lru.maxBytes = bytes
    }

    fun bytes(): Long = lru.bytes

    fun get(key: String): Bitmap? {
        val hit = lru.get(key) ?: return null
        if (hit.isRecycled) return null
        return hit
    }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) lru.put(key, bitmap)
    }

    fun evictAll() {
        lru.clear()
        RenderedBitmapPool.clear()
    }
}

internal object RenderedBitmapPool {
    private const val SLOTS = 3
    private val spare = ArrayDeque<Bitmap>()

    fun take(width: Int, height: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap {
        synchronized(spare) {
            val index = spare.indexOfFirst {
                it.width == width && it.height == height && it.config == config && !it.isRecycled
            }
            if (index >= 0) {
                val bitmap = spare.removeAt(index)
                if (bitmap.config != Bitmap.Config.ARGB_8888 || !bitmap.isMutable || bitmap.config == Bitmap.Config.HARDWARE) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                } else {
                    bitmap.eraseColor(Color.WHITE)
                    return bitmap
                }
            }
        }
        return if (config == Bitmap.Config.ARGB_8888) {
            pdfRenderBitmap(width, height)
        } else {
            Bitmap.createBitmap(width, height, config)
        }
    }

    fun offer(bitmap: Bitmap) {
        if (bitmap.isRecycled || bitmap.config != Bitmap.Config.ARGB_8888 || !bitmap.isMutable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }
        synchronized(spare) {
            if (spare.size >= SLOTS) bitmap.recycle() else spare.addLast(bitmap)
        }
    }

    fun clear() {
        synchronized(spare) {
            spare.forEach { bitmap -> runCatching { if (!bitmap.isRecycled) bitmap.recycle() } }
            spare.clear()
        }
    }
}

/**
 * Framework PdfRenderer leaves some Flate DeviceGray images white. The pixels
 * are still in the file, and OCR can read those when the render's ink is 0.
 */
internal fun pdfEmbeddedGray(pdf: File): Bitmap? {
    val bytes = runCatching { pdf.readBytes() }.getOrNull() ?: return null
    val gray = PdfEmbeddedImage.largestGray(bytes) ?: return null
    val bitmap = Bitmap.createBitmap(gray.width, gray.height, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(gray.pixels.size)
    for (index in pixels.indices) {
        val value = gray.pixels[index].toInt() and 0xFF
        pixels[index] = (0xFF shl 24) or (value shl 16) or (value shl 8) or value
    }
    bitmap.setPixels(pixels, 0, gray.width, 0, 0, gray.width, gray.height)
    android.util.Log.i("EbookTts", "pdf-image embedded gray ${gray.width}x${gray.height} reason=blank-render")
    return bitmap
}

/** Share of pixels that are not paper-white. A blank render stays near zero. */
internal fun pdfInk(bitmap: Bitmap): Int {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return 0
    var dark = 0
    var seen = 0
    val stepX = (bitmap.width / 24).coerceAtLeast(1)
    val stepY = (bitmap.height / 24).coerceAtLeast(1)
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (r < 240 || g < 240 || b < 240) dark++
            seen++
            x += stepX
        }
        y += stepY
    }
    if (seen == 0) return 0
    return (dark * 100) / seen
}

internal fun writePdfPng(pageDir: File, index: Int, bitmap: Bitmap): File {
    val out = File(pageDir, "page-%04d.png".format(index + 1))
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    bitmap.recycle()
    return out
}
