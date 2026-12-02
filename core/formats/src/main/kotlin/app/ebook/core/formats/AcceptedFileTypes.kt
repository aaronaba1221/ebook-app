// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * File types the importer can actually open. Extensions come only from
 * [ImportPickerSpec.extensions]. A kind that never returns [ImportResult.Ok]
 * is not listed as accepted. DjVu is omitted unless this process loaded
 * [KindleCodecs.djvuPages]. HUFF/CDIC is mentioned only when [KindleCodecs.huff]
 * is installed; the Kindle extensions stay, because PalmDoc still opens.
 */
object AcceptedFileTypes {
    const val TITLE = "Accepted file types"
    const val LEAD_IN =
        "These DRM-free files can be imported. Protected or password-locked files are not opened."
    const val NOT_OPENED =
        "Not opened, and DRM is never removed: Adobe ADEPT, Readium LCP, other encrypted EPUBs, " +
            "Kindle DRM, KFX, Topaz, password-protected CBR, encrypted PDF or Word, and old .doc files (save those as DOCX)."

    data class Group(val title: String, val extensions: List<String>, val line: String)

    data class Catalog(
        val title: String = TITLE,
        val leadIn: String = LEAD_IN,
        val groups: List<Group>,
        val notOpened: String = NOT_OPENED,
    )

    fun catalog(djvuLoaded: Boolean, huffLoaded: Boolean): Catalog {
        val grouped = linkedMapOf<Bucket, MutableList<String>>()
        for (ext in ImportPickerSpec.extensions) {
            val bucket = bucketOf(ext) ?: continue
            if (bucket == Bucket.DJVU && !djvuLoaded) continue
            grouped.getOrPut(bucket) { mutableListOf() }.add(ext)
        }
        return Catalog(groups = grouped.map { (bucket, exts) -> lineFor(bucket, exts, huffLoaded) })
    }

    /** Every picker extension this build knows how to classify, including DjVu. */
    fun classifiedExtensions(): List<String> =
        ImportPickerSpec.extensions.filter { bucketOf(it) != null }

    private enum class Bucket {
        EPUB, PDF, COMICS, KINDLE, FICTIONBOOK, WORD, RTF, WEB, MARKDOWN, TEXT, XPS, DJVU, IMAGE,
    }

    private fun bucketOf(ext: String): Bucket? = when (ext) {
        "epub" -> Bucket.EPUB
        "pdf" -> Bucket.PDF
        "cbz", "cbr" -> Bucket.COMICS
        "mobi", "azw", "azw3", "kf8", "prc" -> Bucket.KINDLE
        "fb2" -> Bucket.FICTIONBOOK
        "docx" -> Bucket.WORD
        "rtf" -> Bucket.RTF
        "html", "htm", "xhtml" -> Bucket.WEB
        "md", "markdown" -> Bucket.MARKDOWN
        "txt", "text" -> Bucket.TEXT
        "xps" -> Bucket.XPS
        "djvu", "djv" -> Bucket.DJVU
        "jpg", "jpeg", "png", "webp" -> Bucket.IMAGE
        else -> null
    }

    private fun lineFor(bucket: Bucket, extensions: List<String>, huffLoaded: Boolean): Group {
        val dotted = extensions.joinToString(", ") { ".$it" }
        val (title, line) = when (bucket) {
            Bucket.EPUB -> "EPUB" to "EPUB ($dotted)"
            Bucket.PDF -> "PDF" to "PDF including scanned pages ($dotted)"
            Bucket.COMICS -> "Comics" to comicsLine(extensions)
            Bucket.KINDLE -> "Kindle" to kindleLine(dotted, huffLoaded)
            Bucket.FICTIONBOOK -> "FictionBook" to "FictionBook ($dotted, and a .zip that contains a .fb2)"
            Bucket.WORD -> "Word" to "Word ($dotted)"
            Bucket.RTF -> "Rich text" to "Rich text ($dotted)"
            Bucket.WEB -> "Web page" to "Web page ($dotted)"
            Bucket.MARKDOWN -> "Markdown" to "Markdown ($dotted)"
            Bucket.TEXT -> "Plain text" to "Plain text ($dotted)"
            Bucket.XPS -> "XPS" to "XPS ($dotted)"
            Bucket.DJVU -> "DjVu" to "DjVu ($dotted)"
            Bucket.IMAGE -> "Scanned page images" to "Scanned page images ($dotted)"
        }
        return Group(title, extensions, line)
    }

    private fun comicsLine(extensions: List<String>): String {
        val parts = extensions.map { ext ->
            if (ext == "cbr") ".cbr if it isn’t password-protected" else ".$ext"
        }
        return "Comics (${parts.joinToString("; ")})"
    }

    private fun kindleLine(dotted: String, huffLoaded: Boolean): String {
        val base = "Kindle without DRM ($dotted)"
        return if (huffLoaded) "$base, including HUFF/CDIC" else base
    }
}
