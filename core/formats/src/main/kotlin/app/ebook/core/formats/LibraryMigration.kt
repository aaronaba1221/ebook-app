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
    const val MARKER = ".library-migrated-v3"

    fun looksLikeImportId(title: String): Boolean {
        val leaf = title.trim().substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        return leaf.startsWith("import-") || importId.containsMatchIn(leaf)
    }

    fun meaningful(title: String?): Boolean {
        if (title.isNullOrBlank()) return false
        if (title.equals("book", true)) return false
        if (looksLikeImportId(title)) return false
        return bookTitle(null, File("book.bin"), title) != "Book"
    }

    fun chooseTitle(current: String, candidates: List<String?>): String {
        if (meaningful(current)) return current.trim()
        for (candidate in candidates) {
            val picked = bookTitle(null, File("book.bin"), candidate)
            if (meaningful(picked)) return picked
        }
        return current.ifBlank { "Book" }
    }

    /** A content URI's last path segment, when it is a real file name. */
    fun titleFromSource(uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        val raw = uri.substringAfterLast('/').substringAfterLast(':')
        val decoded = runCatching { java.net.URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
        val leaf = decoded.substringAfterLast('/').substringAfterLast('\\')
        val picked = bookTitle(leaf, File("book.bin"), null)
        return picked.takeIf { meaningful(it) }
    }

    fun headingTitle(html: String): String? =
        Regex("(?is)<h1[^>]*>(.*?)</h1>").find(html)?.let { htmlToText(it.groupValues[1]) }
            ?.takeIf { meaningful(it) }

    fun htmlTitle(html: String): String? =
        Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.let { htmlToText(it.groupValues[1]) }
            ?.takeIf { it.isNotBlank() }

    fun needsMarkupRepair(html: String): Boolean {
        if (bareBr.containsMatchIn(html)) return true
        return countTags(html, "body") || countTags(html, "html")
    }

    private fun countTags(html: String, name: String): Boolean {
        val open = Regex("(?i)<$name\\b").findAll(html).count()
        val close = Regex("(?i)</$name\\b").findAll(html).count()
        return open != close
    }

    /**
     * Lenient HTML parse, then XHTML. Patching individual tags leaves a body
     * the WebView XML parser still rejects.
     */
    fun repairMarkup(html: String): String {
        if (html.isBlank()) return html
        val document = html.contains("<html", ignoreCase = true) || html.contains("<?xml", ignoreCase = true)
        val doc = if (document) org.jsoup.Jsoup.parse(html) else org.jsoup.Jsoup.parseBodyFragment(html)
        doc.outputSettings()
            .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
            .escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml)
            .prettyPrint(false)
            .charset(Charsets.UTF_8)
        val written = if (document) doc.outerHtml() else doc.body().html()
        return written.ifBlank { html }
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
        // Two repairs of the same book share this temp name. The loser of that
        // race must not crash the process when the winner already moved it.
        if (!temp.isFile) return epub.isFile
        if (!temp.renameTo(epub) && temp.isFile) {
            runCatching { temp.copyTo(epub, overwrite = true) }
            temp.delete()
        }
        return epub.isFile
    }

    fun repairTree(root: File) {
        if (!root.isDirectory) return
        root.walkTopDown().filter { it.isFile && isHtml(it.name) }.forEach { file ->
            val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
            val repaired = repairMarkup(text)
            if (repaired != text) file.writeText(repaired)
        }
    }

    private fun repairedBytes(name: String, bytes: ByteArray): ByteArray {
        if (!isHtml(name)) return bytes
        val text = bytes.toString(Charsets.UTF_8)
        val repaired = repairMarkup(text)
        return if (repaired == text) bytes else repaired.toByteArray(Charsets.UTF_8)
    }

    private fun isHtml(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext == "xhtml" || ext == "html" || ext == "htm"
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
