// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.app.ActivityManager
import android.content.Context
import app.ebook.core.formats.FormatCaches
import app.ebook.core.formats.cache.DiskContentCache
import app.ebook.core.formats.cache.MemoryTrim
import app.ebook.core.formats.cache.PageCacheBudget
import app.ebook.importing.FlavorPdfPages
import app.ebook.importing.PdfBitmapCache
import app.ebook.ui.theme.ThemeArtCache
import java.io.File

/**
 * Drops decoded pages, theme bitmaps, and the open PDF renderer when the process
 * is under memory pressure. The import-reuse index is left on disk so a book is
 * not parsed again. largeHeap is not set: the caches are bounded instead.
 */
object AppMemory {
    fun install(context: Context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memoryClass = manager?.memoryClass ?: 128
        PdfBitmapCache.setBudget(PageCacheBudget.bytes(memoryClass))
    }

    fun trim(level: Int) {
        if (!MemoryTrim.dropsCaches(level)) return
        app.ebook.qa.QaRuntime.event("trim", mapOf("level" to level.toString()))
        PdfBitmapCache.evictAll()
        FlavorPdfPages.closeOpenDocument()
        ThemeArtCache.clear()
        FormatCaches.clear()
        val root = appContext?.let { File(it.filesDir, "page-cache") } ?: return
        runCatching { DiskContentCache(root).clear() }
    }

    @Volatile var appContext: Context? = null
}
