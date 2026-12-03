// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * Turns the pixel place and [Book.lastLocator] into one [Locator].
 *
 * The position store is the place the reader wrote on the last pause, so a stored record wins.
 * [Book.lastLocator] is used when the store is empty. A legacy `chapter scrollY …` record is
 * migrated; it is not left as pixels. Fixed formats become a page index plus an in-page offset.
 * Reflow formats keep the pixel scroll beside a progression when the chapter's max scroll is known.
 */
object LocatorMigration {
    fun fromLegacy(
        position: LegacyReadingPosition,
        format: BookFormat? = null,
        maxScroll: Int? = null,
        text: String? = null,
    ): Locator {
        val chapter = position.chapter.coerceAtLeast(0)
        val scroll = position.scrollY.coerceAtLeast(0)
        val chars = position.charOffset.coerceAtLeast(0)
        val sentence = position.sentenceIndex.coerceAtLeast(0)
        val zoom = position.zoom.coerceIn(1f, 4f)
        if (format?.isFixedPage() == true) {
            return Locator.fixed(
                pageIndex = chapter,
                inPageOffset = chars,
                mediaType = format.placeMediaType(),
                zoom = zoom,
                sentenceIndex = sentence,
                scrollY = scroll,
            )
        }
        val progression = maxScroll?.takeIf { it > 0 }?.let { (scroll.toDouble() / it).coerceIn(0.0, 1.0) }
        val context = text?.let { LocatorText.at(it, chars) }
        return Locator.reflow(
            href = Locator.chapterHref(chapter),
            progression = progression,
            before = context?.before,
            highlight = context?.highlight,
            after = context?.after,
            extras = mapOf(
                Locator.SCROLL_Y to scroll.toString(),
                Locator.CHAR_OFFSET to chars.toString(),
                Locator.SENTENCE_INDEX to sentence.toString(),
                Locator.ZOOM to zoom.toString(),
            ),
        )
    }

    fun toLegacy(locator: Locator): LegacyReadingPosition = LegacyReadingPosition(
        chapter = locator.chapterIndex(),
        scrollY = locator.scrollY(),
        charOffset = if (locator.href.startsWith("page/")) locator.inPageOffset() else locator.charOffset(),
        sentenceIndex = locator.sentenceIndex(),
        zoom = locator.zoom(),
    )

    fun parseStored(
        raw: String,
        format: BookFormat? = null,
        maxScroll: Int? = null,
        text: String? = null,
    ): Locator? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) return Locator.parse(trimmed)
        val legacy = LegacyReadingPosition.decode(trimmed) ?: return null
        return fromLegacy(legacy, format, maxScroll, text)
    }

    fun resolve(
        stored: String?,
        bookLocatorJson: String?,
        format: BookFormat? = null,
        maxScroll: Int? = null,
        text: String? = null,
    ): Locator? {
        val fromStore = stored?.let { parseStored(it, format, maxScroll, text) }
        if (fromStore != null) return fromStore
        return bookLocatorJson?.let { Locator.parse(it) }
    }
}
