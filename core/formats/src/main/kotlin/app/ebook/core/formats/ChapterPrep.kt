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

    private const val PARSER_VERSION = 3

    private val cache = object : LinkedHashMap<String, Prepared>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Prepared>?) = size > 32
    }

    fun clearMemory() = synchronized(cache) { cache.clear() }

    fun prepare(
        html: String,
        baseDir: File,
        sandbox: File,
        transparentPage: Boolean = false,
        textColorHex: String? = null,
    ): Prepared {
        val key = "$PARSER_VERSION:" + html.length.toString() + ":" + html.hashCode() + ":" + baseDir.path + ":" +
            sandbox.path + ":" + transparentPage + ":" + textColorHex
        synchronized(cache) { cache[key] }?.let { return it.copy(elapsedNs = 0L) }
        readDisk(sandbox, key)?.let { hit ->
            synchronized(cache) { cache[key] = hit }
            return hit.copy(elapsedNs = 0L)
        }
        val started = System.nanoTime()
        val linked = ChapterDocuments.withWordLinks(
            HtmlInliner.inline(html, baseDir, sandbox, transparentPage, textColorHex),
        )
        val plain = ChapterDocuments.parse(linked).plain
        val prepared = Prepared(linked, plain, System.nanoTime() - started)
        synchronized(cache) { cache[key] = prepared }
        writeDisk(sandbox, key, prepared)
        return prepared
    }

    private fun diskDir(sandbox: File): File = File(sandbox, ".prep")

    private fun diskFile(sandbox: File, key: String, suffix: String): File =
        File(diskDir(sandbox), key.hashCode().toUInt().toString(16) + suffix)

    private fun readDisk(sandbox: File, key: String): Prepared? {
        val htmlFile = diskFile(sandbox, key, ".html")
        val plainFile = diskFile(sandbox, key, ".txt")
        val keyFile = diskFile(sandbox, key, ".key")
        if (!htmlFile.isFile || !plainFile.isFile || !keyFile.isFile) return null
        if (runCatching { keyFile.readText() }.getOrNull() != key) return null
        return runCatching { Prepared(htmlFile.readText(), plainFile.readText(), 0L) }.getOrNull()
    }

    private fun writeDisk(sandbox: File, key: String, prepared: Prepared) {
        runCatching {
            val dir = diskDir(sandbox)
            dir.mkdirs()
            diskFile(sandbox, key, ".key").writeText(key)
            diskFile(sandbox, key, ".html").writeText(prepared.linkedHtml)
            diskFile(sandbox, key, ".txt").writeText(prepared.plain)
        }
    }
}
