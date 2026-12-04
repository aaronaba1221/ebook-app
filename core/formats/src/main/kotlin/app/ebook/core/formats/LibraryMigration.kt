// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Titles and markup fixed at import time. Older shelf rows still have the
 * temp-file title and HTML `<br>` that a strict XML parser rejects. Repair
 * rewrites those bytes in the reading copy and leaves the locator, id, and
 * source file alone.
 */
internal object LibraryMigration {
    private val bareBr = Regex("<br(\\s[^>/]*)?>", RegexOption.IGNORE_CASE)
    private val importId = Regex("(?i)import-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    const val MARKER = ".library-migrated-v1"

    fun looksLikeImportId(title: String): Boolean {
        val leaf = title.trim().substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        return leaf.startsWith("import-") || importId.containsMatchIn(leaf)
    }

    fun chooseTitle(current: String, candidates: List<String?>): String {
        if (!looksLikeImportId(current) && current.isNotBlank() && current != "Book") return current
        for (candidate in candidates) {
            val picked = bookTitle(null, File("book.bin"), candidate)
            if (picked != "Book" && !looksLikeImportId(picked)) return picked
        }
        return current.ifBlank { "Book" }
    }

    fun htmlTitle(html: String): String? =
        Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.let { htmlToText(it.groupValues[1]) }
            ?.takeIf { it.isNotBlank() }

    fun needsMarkupRepair(html: String): Boolean = bareBr.containsMatchIn(html)

    fun repairMarkup(html: String): String {
        if (!needsMarkupRepair(html)) return html
        return bareBr.replace(html) { match ->
            val attrs = match.groupValues[1]
            if (attrs.isBlank()) "<br/>" else "<br$attrs/>"
        }
    }

    /** Rewrites xhtml entries that contain a bare br. Returns true when the zip changed. */
    fun repairZip(epub: File): Boolean {
        if (!epub.isFile) return false
        val parent = epub.parentFile ?: return false
        val temp = File(parent, epub.name + ".repair")
        var changed = false
        try {
            ZipFile(epub).use { zip ->
                ZipOutputStream(temp.outputStream().buffered()).use { out ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        val next = repairedBytes(entry.name, bytes)
                        if (next !== bytes) changed = true
                        put(out, entry.name, next, stored = entry.name == "mimetype")
                    }
                }
            }
        } catch (_: Exception) {
            temp.delete()
            return false
        }
        if (!changed) {
            temp.delete()
            return false
        }
        if (!temp.renameTo(epub)) {
            temp.copyTo(epub, overwrite = true)
            temp.delete()
        }
        return true
    }

    fun repairTree(root: File) {
        if (!root.isDirectory) return
        root.walkTopDown().filter { it.isFile && isMarkup(it.name) }.forEach { file ->
            val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
            if (!needsMarkupRepair(text)) return@forEach
            file.writeText(repairMarkup(text))
        }
    }

    private fun repairedBytes(name: String, bytes: ByteArray): ByteArray {
        if (!isMarkup(name)) return bytes
        val text = bytes.toString(Charsets.UTF_8)
        if (!needsMarkupRepair(text)) return bytes
        return repairMarkup(text).toByteArray(Charsets.UTF_8)
    }

    private fun isMarkup(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext == "xhtml" || ext == "html" || ext == "htm" || ext == "xml" || ext == "opf"
    }

    private fun put(zip: ZipOutputStream, name: String, bytes: ByteArray, stored: Boolean) {
        val entry = ZipEntry(name)
        entry.time = 0L
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            val crc = java.util.zip.CRC32()
            crc.update(bytes)
            entry.crc = crc.value
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }
}
