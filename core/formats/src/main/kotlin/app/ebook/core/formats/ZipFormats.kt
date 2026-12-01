// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import java.io.File
import java.util.zip.ZipFile

internal object ZipFormats {
    fun convertDocx(file: File): ImportResult {
        ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name.replace('\\', '/') }.toList()
            if (names.any { it.equals("EncryptionInfo", true) || it.equals("EncryptedPackage", true) }) {
                return ImportResult.Rejected(Messages.officeEncrypted, drm = true)
            }
            val document = zip.getEntry("word/document.xml")
                ?: return ImportResult.Rejected("That DOCX file has no word/document.xml.", drm = false)
            val xml = zip.getInputStream(document).use { it.readBytes() }
            val doc = parseXml(xml)
            val paragraphs = doc.documentElement.descendants("p")
            val body = StringBuilder()
            val plain = StringBuilder()
            for (paragraph in paragraphs) {
                val text = paragraph.descendants("t").joinToString("") { it.textDeep() }
                if (text.isBlank()) continue
                val style = paragraph.descendants("pStyle").firstOrNull()?.attr("val").orEmpty()
                val heading = Regex("(?i)heading\\s*([1-6])").find(style)?.groupValues?.get(1)?.toIntOrNull()
                if (plain.isNotEmpty()) plain.append("\n\n")
                plain.append(text.trim())
                if (heading != null) {
                    body.append("<h$heading>").append(xmlEscape(text.trim())).append("</h$heading>\n")
                } else {
                    body.append("<p>").append(xmlEscape(text.trim())).append("</p>\n")
                }
            }
            val core = zip.getEntry("docProps/core.xml")
            var title = ""
            val authors = mutableListOf<String>()
            if (core != null) {
                val meta = parseXml(zip.getInputStream(core).use { it.readBytes() }).documentElement
                title = meta.descendants("title").firstOrNull()?.textDeep()?.trim().orEmpty()
                meta.descendants("creator").firstOrNull()?.textDeep()?.trim()?.takeIf { it.isNotEmpty() }?.let { authors += it }
            }
            if (title.isBlank()) title = file.nameWithoutExtension
            val text = plain.toString().trim()
            val chapter = EpubChapter(title, xhtmlDocument(title, body.toString().ifBlank { "<p></p>" }), text)
            return ImportResult.Ok(document(BookFormat.DOCX, title, authors, text, listOf(chapter)))
        }
    }

    fun convertFb2(bytes: ByteArray, fallbackTitle: String): ImportResult {
        val doc = parseXml(bytes)
        val root = doc.documentElement
        if (!root.local().equals("FictionBook", true)) {
            return ImportResult.Rejected("That file is not FictionBook.", drm = false)
        }
        val titleInfo = root.descendants("title-info").firstOrNull()
        val title = titleInfo?.descendants("book-title")?.firstOrNull()?.textDeep()?.trim().orEmpty()
            .ifBlank { fallbackTitle }
        val authors = titleInfo?.descendants("author")?.map { author ->
            listOfNotNull(
                author.children("first-name").firstOrNull()?.textDeep()?.trim(),
                author.children("last-name").firstOrNull()?.textDeep()?.trim(),
            ).filter { it.isNotEmpty() }.joinToString(" ")
        }?.filter { it.isNotBlank() } ?: emptyList()
        val sections = root.children("body").flatMap { it.children("section") }.ifEmpty {
            root.descendants("section")
        }
        val chapters = if (sections.isEmpty()) {
            val text = htmlToText(root.textDeep())
            listOf(EpubChapter(title, xhtmlDocument(title, paragraphsToHtml(text)), text))
        } else {
            sections.mapIndexed { index, section ->
                val heading = section.children("title").firstOrNull()?.textDeep()?.trim().orEmpty()
                    .ifBlank { "Section ${index + 1}" }
                val paras = section.descendants("p").map { it.textDeep().trim() }.filter { it.isNotEmpty() }
                val text = paras.joinToString("\n\n")
                val html = "<h1>${xmlEscape(heading)}</h1>\n" + paras.joinToString("\n") { "<p>${xmlEscape(it)}</p>" }
                EpubChapter(heading, xhtmlDocument(heading, html), text)
            }
        }
        val speakable = chapters.joinToString("\n\n") { chapter ->
            listOf(chapter.title, chapter.text).filter { it.isNotBlank() }.joinToString("\n\n")
        }
        return ImportResult.Ok(document(BookFormat.FB2, title, authors, speakable, chapters))
    }

    fun convertCbz(file: File): ImportResult {
        ZipFile(file).use { zip ->
            val images = zip.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name.replace('\\', '/') }
                .filter { isPageImage(it) }
                .sortedWith(::naturalCompare)
                .toList()
            if (images.isEmpty()) return ImportResult.Rejected("That CBZ archive has no page images.", drm = false)
            var title = file.nameWithoutExtension
            var summary = ""
            val comic = zip.getEntry("ComicInfo.xml") ?: zip.entries().asSequence().firstOrNull {
                it.name.endsWith("ComicInfo.xml", true)
            }
            if (comic != null) {
                val xml = zip.getInputStream(comic).use { it.readBytes() }.toString(Charsets.UTF_8)
                title = tag(xml, "Title").ifBlank { title }
                summary = tag(xml, "Summary")
            }
            val chapters = images.mapIndexed { index, name ->
                val bytes = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
                val href = "images/page-${index + 1}.${name.substringAfterLast('.', "img").lowercase()}"
                val pageTitle = "Page ${index + 1}"
                val html = """<h1>${xmlEscape(pageTitle)}</h1><p><img src="$href" alt="${xmlEscape(pageTitle)}"/></p>"""
                EpubChapter(
                    pageTitle,
                    xhtmlDocument(pageTitle, html),
                    "",
                    listOf(EpubBinary(href, mediaType(href), bytes)),
                )
            }
            val speakable = summary.trim()
            return ImportResult.Ok(
                document(BookFormat.CBZ, title, emptyList(), speakable, chapters, fixedLayout = true, mode = ReadMode.PAGES),
            )
        }
    }

    private fun tag(xml: String, name: String): String =
        Regex("(?is)<$name>(.*?)</$name>").find(xml)?.let { htmlToText(it.groupValues[1]) }.orEmpty()

    private fun isPageImage(name: String): Boolean {
        val base = name.substringAfterLast('/')
        if (base.startsWith(".") || name.startsWith("__MACOSX")) return false
        val ext = base.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "gif", "webp")
    }

    private fun mediaType(href: String) = when (href.substringAfterLast('.').lowercase()) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }
}

internal fun naturalCompare(a: String, b: String): Int {
    val ta = naturalTokens(a)
    val tb = naturalTokens(b)
    val n = minOf(ta.size, tb.size)
    for (i in 0 until n) {
        val left = ta[i]
        val right = tb[i]
        val cmp = if (left is Int && right is Int) left.compareTo(right) else left.toString().compareTo(right.toString(), ignoreCase = true)
        if (cmp != 0) return cmp
    }
    return ta.size.compareTo(tb.size)
}

private fun naturalTokens(value: String): List<Any> {
    val out = mutableListOf<Any>()
    val regex = Regex("\\d+|\\D+")
    for (part in regex.findAll(value)) {
        val token = part.value
        out += token.toIntOrNull() ?: token
    }
    return out
}

internal fun document(
    format: BookFormat,
    title: String,
    authors: List<String>,
    speakable: String,
    chapters: List<EpubChapter>,
    fixedLayout: Boolean = false,
    mode: ReadMode = ReadMode.REFLOW,
    needsPlatformPdf: Boolean = false,
    needsImageOcr: Boolean = false,
): ImportedDocument {
    val epub = EpubPackage.write(EpubSpec(title, authors, chapters, fixedLayout))
    return ImportedDocument(
        format = format,
        title = title,
        authors = authors,
        fixedLayout = fixedLayout,
        mode = mode,
        speakableText = speakable,
        epubBytes = epub,
        needsPlatformPdf = needsPlatformPdf,
        needsImageOcr = needsImageOcr,
    )
}
