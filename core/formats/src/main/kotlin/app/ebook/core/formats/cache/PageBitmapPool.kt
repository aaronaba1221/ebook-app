// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

/**
 * Fixed number of page buffers. A long comic or PDF reuses them, so the bytes in
 * use plateau at [slots] times one page instead of growing with the page count.
 */
class PageBitmapPool(
    private val slots: Int,
    private val pageBytes: Int,
) {
    private val free = ArrayDeque<ByteArray>()
    private var live = 0
    var peakBytes: Int = 0
        private set
    var allocatedBytes: Int = 0
        private set

    fun acquire(): ByteArray {
        val buffer = if (free.isEmpty()) {
            ByteArray(pageBytes).also { allocatedBytes += pageBytes }
        } else {
            free.removeFirst()
        }
        live++
        peakBytes = maxOf(peakBytes, live * pageBytes)
        return buffer
    }

    fun release(buffer: ByteArray) {
        live = (live - 1).coerceAtLeast(0)
        if (free.size < slots) free.addLast(buffer)
    }

    fun scrub(pages: Int) {
        repeat(pages) {
            val buffer = acquire()
            release(buffer)
        }
    }
}

/** Previous and next page only. The reader does not prefetch a chapter. */
object PageWindow {
    fun prefetch(index: Int, count: Int): List<Int> =
        listOf(index - 1, index + 1).filter { it in 0 until count }
}
