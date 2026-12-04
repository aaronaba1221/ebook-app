// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import java.io.File
import java.util.zip.ZipFile

/** XPS / OpenXPS fixed pages. Text comes from Glyphs UnicodeString. No password is attempted. */
internal object XpsConvert {
    fun convert(file: File, displayName: String? = null): ImportResult {
        ZipFile(file).use { zip ->
            val pages = zip.entries().asSequence()
                .map { it.name.replace('\\', '/') }
                .filter { it.endsWith(".fpage", true) }
                .sortedWith(::naturalCompare)
                .toList()
            if (pages.isEmpty()) return ImportResult.Rejected("That XPS file has no pages.", drm = false)
            val chapters = pages.mapIndexed { index, name ->
                val xml = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }.toString(Charsets.UTF_8)
                val text = Regex("UnicodeString\\s*=\\s*\"([^\"]*)\"")
                    .findAll(xml)
                    .joinToString(" ") { decodeXmlEntities(it.groupValues[1]) }
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val title = "Page ${index + 1}"
                EpubChapter(title, xhtmlDocument(title, paragraphsToHtml(text)), text)
            }
            val speakable = chapters.joinToString("\n\n") { it.text }.trim()
            return ImportResult.Ok(
                document(BookFormat.XPS, bookTitle(displayName, file), emptyList(), speakable, chapters),
            )
        }
    }
}
