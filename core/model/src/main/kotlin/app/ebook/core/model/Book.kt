// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * Formats the importer can recognise. Detection uses magic bytes and container structure.
 * A MIME type or extension is only a hint: providers often label .mobi, .azw3, .fb2, .cbr and .djvu
 * as application/octet-stream.
 */
enum class BookFormat(val mimeTypes: Set<String>) {
    EPUB(setOf("application/epub+zip")),
    PDF(setOf("application/pdf")),
    CBZ(setOf("application/vnd.comicbook+zip", "application/x-cbz")),
    CBR(setOf("application/vnd.comicbook-rar", "application/x-cbr", "application/x-rar-compressed")),
    FB2(setOf("application/x-fictionbook+xml", "application/x-fictionbook")),
    MOBI(setOf("application/x-mobipocket-ebook", "application/vnd.amazon.mobi8-ebook")),
    AZW3(setOf("application/vnd.amazon.ebook", "application/x-mobi8-ebook", "application/x-azw3")),
    TXT(setOf("text/plain")),
    HTML(setOf("text/html", "application/xhtml+xml")),
    MARKDOWN(setOf("text/markdown", "text/x-markdown")),
    RTF(setOf("application/rtf", "text/rtf")),
    DOCX(setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
    DJVU(setOf("image/vnd.djvu", "image/x-djvu", "image/vnd.djvu+multipage")),
    XPS(setOf("application/vnd.ms-xpsdocument", "application/oxps")),
    SCANNED_IMAGES(setOf("image/jpeg", "image/png", "image/webp")),
    ;

    companion object {
        fun fromMimeType(mime: String?): BookFormat? =
            mime?.lowercase()?.substringBefore(';')?.trim()?.let { m -> entries.firstOrNull { m in it.mimeTypes } }
    }
}

/** Text formats that open in the Readium navigator. Fixed pages stay on our own viewer. */
fun BookFormat.readsAsText(): Boolean = when (this) {
    BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3, BookFormat.FB2,
    BookFormat.TXT, BookFormat.HTML, BookFormat.MARKDOWN, BookFormat.RTF,
    BookFormat.DOCX, BookFormat.XPS,
    -> true
    else -> false
}

/** A book in the library. [sourceUri] is a persisted SAF content URI string. */
data class Book(
    val id: String,
    val title: String,
    val authors: List<String>,
    val format: BookFormat,
    val sourceUri: String,
    val addedAtEpochMs: Long,
    val lastLocator: ReadingLocator? = null,
    val isDrmProtected: Boolean = false,
    /** App-private directory holding the reading copy. Null until import has written one. */
    val readingCopyPath: String? = null,
    /** True while import or OCR is still running. The shelf does not open these rows. */
    val importing: Boolean = false,
)

/**
 * Format-neutral reading position. [json] is a Readium `Locator` serialised as JSON (Readium 3.x), stored as-is so
 * positions survive re-flow and font changes.
 */
@JvmInline
value class ReadingLocator(val json: String)

/**
 * Half-open range [start, end) of UTF-16 code-unit offsets into a text (voice-package spec v1 convention).
 */
data class TextRange(val start: Int, val end: Int) {
    init {
        require(start >= 0) { "start must be >= 0, was $start" }
        require(end >= start) { "end ($end) must be >= start ($start)" }
    }

    val length: Int get() = end - start
    operator fun contains(offset: Int): Boolean = offset in start until end
}
