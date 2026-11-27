// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/** Formats from the v1 support matrix. Detection happens on import (SAF), never by file extension alone. */
enum class BookFormat(val mimeTypes: Set<String>) {
    EPUB(setOf("application/epub+zip")),
    PDF(setOf("application/pdf")),
    CBZ(setOf("application/vnd.comicbook+zip", "application/x-cbz")),
    FB2(setOf("application/x-fictionbook+xml")),
    MOBI(setOf("application/x-mobipocket-ebook")),
    TXT(setOf("text/plain")),
    HTML(setOf("text/html")),
    MARKDOWN(setOf("text/markdown")),
    DOCX(setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
    SCANNED_IMAGES(setOf("image/jpeg", "image/png", "image/webp")),
    ;

    companion object {
        fun fromMimeType(mime: String?): BookFormat? =
            mime?.lowercase()?.substringBefore(';')?.trim()?.let { m -> entries.firstOrNull { m in it.mimeTypes } }
    }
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
