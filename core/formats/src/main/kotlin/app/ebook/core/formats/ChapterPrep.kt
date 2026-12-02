// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File

/**
 * Inlines images, inserts word anchors, and extracts speakable text once per chapter.
 * Callers should run [prepare] off the main thread. The cache is the chapter that was
 * already prepared, so opening it again does not repeat the scan.
 */
object ChapterPrep {
    data class Prepared(val linkedHtml: String, val plain: String, val elapsedNs: Long)

    private val cache = object : LinkedHashMap<String, Prepared>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Prepared>?) = size > 4
    }

    fun prepare(
        html: String,
        baseDir: File,
        sandbox: File,
        transparentPage: Boolean = false,
        textColorHex: String? = null,
    ): Prepared {
        val key = html.length.toString() + ":" + html.hashCode() + ":" + baseDir.path + ":" +
            sandbox.path + ":" + transparentPage + ":" + textColorHex
        synchronized(cache) { cache[key] }?.let { return it.copy(elapsedNs = 0L) }
        val started = System.nanoTime()
        val linked = ChapterDocuments.withWordLinks(
            HtmlInliner.inline(html, baseDir, sandbox, transparentPage, textColorHex),
        )
        val plain = ChapterDocuments.parse(linked).plain
        val prepared = Prepared(linked, plain, System.nanoTime() - started)
        synchronized(cache) { cache[key] = prepared }
        return prepared
    }
}
