// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

/**
 * Levels match [android.content.ComponentCallbacks2]. RUNNING_CRITICAL and every
 * stronger signal drop process caches. largeHeap is intentionally not used: a bigger
 * heap hides the same unbounded bitmaps and strings until a larger OOM.
 */
object MemoryTrim {
    const val RUNNING_MODERATE = 5
    const val RUNNING_LOW = 10
    const val RUNNING_CRITICAL = 15
    const val UI_HIDDEN = 20
    const val COMPLETE = 80

    /** True when caches must be dropped. RUNNING_LOW (10) is below this line. */
    fun dropsCaches(level: Int): Boolean = level >= RUNNING_CRITICAL
}

/**
 * Fraction of the activity memory class used for decoded pages.
 * A 16 MB test class yields a 2 MB page cache, so a regression that keeps every
 * page fails before the device heap does.
 */
object PageCacheBudget {
    const val TEST_MEMORY_CLASS_MB = 16

    fun bytes(memoryClassMb: Int): Long {
        val heap = memoryClassMb.coerceAtLeast(1).toLong() * 1024L * 1024L
        return (heap / 8L).coerceIn(1L * 1024L * 1024L, 64L * 1024L * 1024L)
    }
}
