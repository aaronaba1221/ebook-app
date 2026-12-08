// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

import app.ebook.core.formats.ImportedDocument
import app.ebook.core.formats.MiniJson
import app.ebook.core.formats.ReadMode
import app.ebook.core.formats.jsonString
import app.ebook.core.model.BookFormat
import java.io.File

/**
 * A parsed book, keyed by the source bytes and [ConverterVersion].
 * A second import of the same file reads this instead of parsing again.
 */
class ImportReuseStore(
    root: File,
    version: Int = ConverterVersion.CURRENT,
    maxBytes: Long = 256L * 1024L * 1024L,
    usableSpace: () -> Long = { root.usableSpace.let { if (it <= 0L) Long.MAX_VALUE else it } },
) {
    private val disk = DiskContentCache(root, version, maxBytes, usableSpace)

    fun find(contentHash: String): ImportedDocument? {
        val metaFile = disk.get(contentHash, "meta") ?: return null
        val map = runCatching { MiniJson.parse(metaFile.readText()) as? Map<*, *> }.getOrNull() ?: return null
        val format = runCatching { BookFormat.valueOf(map["format"].jsonString()) }.getOrNull() ?: return null
        val mode = runCatching { ReadMode.valueOf(map["mode"].jsonString()) }.getOrDefault(ReadMode.REFLOW)
        val authors = map["authors"].let { raw ->
            (raw as? List<*>)?.map { it.jsonString() } ?: emptyList()
        }
        return ImportedDocument(
            format = format,
            title = map["title"].jsonString().ifBlank { "Book" },
            authors = authors,
            fixedLayout = map["fixedLayout"] == true,
            mode = mode,
            speakableText = map["speakable"].jsonString(),
            epubBytes = null,
            epubSource = disk.get(contentHash, "epub"),
            needsPlatformPdf = map["needsPlatformPdf"] == true,
            needsImageOcr = map["needsImageOcr"] == true,
            pageCount = (map["pageCount"] as? Long)?.toInt() ?: (map["pageCount"] as? Int) ?: 0,
        )
    }

    fun save(contentHash: String, document: ImportedDocument) {
        val speakable = document.speakableText.take(80_000)
        val meta = MiniJson.encode(
            mapOf(
                "version" to ConverterVersion.CURRENT,
                "format" to document.format.name,
                "title" to document.title,
                "authors" to document.authors,
                "fixedLayout" to document.fixedLayout,
                "mode" to document.mode.name,
                "speakable" to speakable,
                "needsPlatformPdf" to document.needsPlatformPdf,
                "needsImageOcr" to document.needsImageOcr,
                "pageCount" to document.pageCount,
            ),
        ).toByteArray(Charsets.UTF_8)
        disk.put(contentHash, "meta", bytes = meta)
        val bytes = document.epubBytes
        val source = document.epubSource
        when {
            bytes != null -> disk.put(contentHash, "epub", bytes = bytes)
            source != null && source.isFile -> disk.putFile(contentHash, "epub", "", source)
        }
    }
}
