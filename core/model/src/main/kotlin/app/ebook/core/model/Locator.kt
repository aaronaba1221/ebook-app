// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * A reading place in the shape of a Readium 3 Locator.
 *
 * Reflowable books use [href] plus [progression] (0–1 inside the resource) plus the text
 * context. Fixed books (PDF, DjVu, comics, scans) use [pageIndex] plus [inPageOffset].
 * Extra keys sit beside `progression` inside `locations`, which is where Readium keeps
 * extension locations. The JSON is what [ReadingLocator] stores.
 */
data class Locator(
    val href: String,
    val type: String,
    val title: String? = null,
    val fragments: List<String> = emptyList(),
    val progression: Double? = null,
    val position: Int? = null,
    val totalProgression: Double? = null,
    val extras: Map<String, String> = emptyMap(),
    val before: String? = null,
    val highlight: String? = null,
    val after: String? = null,
) {
    fun json(): String = LocatorJson.write(this)

    fun chapterIndex(): Int =
        extras[PAGE_INDEX]?.toIntOrNull()
            ?: pageHref.find(href)?.groupValues?.get(1)?.toIntOrNull()
            ?: spineHref.find(href)?.groupValues?.get(1)?.toIntOrNull()
            ?: 0

    fun scrollY(): Int = extras[SCROLL_Y]?.toIntOrNull() ?: 0

    fun charOffset(): Int = extras[CHAR_OFFSET]?.toIntOrNull() ?: 0

    fun sentenceIndex(): Int = extras[SENTENCE_INDEX]?.toIntOrNull() ?: 0

    fun zoom(): Float = extras[ZOOM]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1f

    fun pageIndex(): Int = extras[PAGE_INDEX]?.toIntOrNull()
        ?: pageHref.find(href)?.groupValues?.get(1)?.toIntOrNull()
        ?: chapterIndex()

    fun inPageOffset(): Int = extras[IN_PAGE_OFFSET]?.toIntOrNull() ?: charOffset()

    fun readerLayout(): String? = extras[READER_LAYOUT]?.takeIf { it == "PAGED" || it == "SCROLL" }

    fun withReaderLayout(name: String): Locator =
        copy(extras = extras + (READER_LAYOUT to name))

    /**
     * A navigator locator often has a href and a progression but not the spoken
     * character offset. Keep the offset, or a pause reports playhead 0.
     */
    fun carrySpokenPlace(previous: Locator): Locator {
        val same = href.substringBefore('#') == previous.href.substringBefore('#')
        if (!same) return this
        val charOffset = if (extras.containsKey(CHAR_OFFSET)) charOffset() else previous.charOffset()
        val sentence = if (extras.containsKey(SENTENCE_INDEX)) sentenceIndex() else previous.sentenceIndex()
        val inPage = if (extras.containsKey(IN_PAGE_OFFSET)) inPageOffset() else previous.inPageOffset()
        return copy(
            progression = progression ?: previous.progression,
            extras = previous.extras + extras + mapOf(
                CHAR_OFFSET to charOffset.coerceAtLeast(0).toString(),
                SENTENCE_INDEX to sentence.coerceAtLeast(0).toString(),
                IN_PAGE_OFFSET to inPage.coerceAtLeast(0).toString(),
            ),
            before = before ?: previous.before,
            highlight = highlight ?: previous.highlight,
            after = after ?: previous.after,
        )
    }

    fun withResume(charOffset: Int, sentenceIndex: Int, text: String? = null): Locator {
        val context = text?.let { LocatorText.at(it, charOffset) }
        val at = charOffset.coerceAtLeast(0).toString()
        val fraction = text?.takeIf { it.length > 1 }?.let {
            (charOffset.coerceAtLeast(0).toDouble() / it.length).coerceIn(0.0, 1.0)
        }
        return copy(
            progression = fraction ?: progression,
            extras = extras + mapOf(
                CHAR_OFFSET to at,
                SENTENCE_INDEX to sentenceIndex.coerceAtLeast(0).toString(),
                // Fixed pages read [IN_PAGE_OFFSET] first. A tap must move that too,
                // or speech and the highlight stay at the old in-page offset.
                IN_PAGE_OFFSET to at,
            ),
            before = context?.before ?: before,
            highlight = context?.highlight ?: highlight,
            after = context?.after ?: after,
        )
    }

    fun withScroll(scrollY: Int, maxScroll: Int?): Locator {
        // -1 is the previous-chapter sentinel (open on the last viewport). A real pixel is >= 0.
        val y = if (scrollY < 0) -1 else scrollY
        val progression = if (y >= 0) {
            maxScroll?.takeIf { it > 0 }?.let { (y.toDouble() / it).coerceIn(0.0, 1.0) }
        } else {
            null
        }
        return copy(progression = progression ?: this.progression, extras = extras + (SCROLL_Y to y.toString()))
    }

    fun withZoom(zoom: Float): Locator =
        copy(extras = extras + (ZOOM to zoom.coerceIn(1f, 4f).toString()))

    /** Character offset inside the fixed page. The same value is the display offset the voice uses. */
    fun withInPageOffset(offset: Int): Locator {
        val value = offset.coerceAtLeast(0).toString()
        return copy(extras = extras + (IN_PAGE_OFFSET to value) + (CHAR_OFFSET to value))
    }

    companion object {
        const val SCROLL_Y = "scrollY"
        const val CHAR_OFFSET = "charOffset"
        const val SENTENCE_INDEX = "sentenceIndex"
        const val ZOOM = "zoom"
        const val PAGE_INDEX = "pageIndex"
        const val IN_PAGE_OFFSET = "inPageOffset"
        const val READER_LAYOUT = "readerLayout"

        private val spineHref = Regex("""spine/(\d+)\.xhtml""")
        private val pageHref = Regex("""page/(\d+)""")

        fun chapterHref(index: Int): String = "spine/${index.coerceAtLeast(0)}.xhtml"

        fun pageHref(index: Int): String = "page/${index.coerceAtLeast(0)}"

        fun reflowStart(): Locator = reflow(href = chapterHref(0), progression = 0.0)

        fun reflow(
            href: String,
            progression: Double? = null,
            title: String? = null,
            before: String? = null,
            highlight: String? = null,
            after: String? = null,
            extras: Map<String, String> = emptyMap(),
        ): Locator = Locator(
            href = href,
            type = "application/xhtml+xml",
            title = title,
            progression = progression?.takeIf { it in 0.0..1.0 },
            extras = extras,
            before = before,
            highlight = highlight,
            after = after,
        )

        /** [pageIndex] is zero-based. Readium's `locations.position` is one-based, so it is stored as pageIndex + 1. */
        fun fixed(
            pageIndex: Int,
            inPageOffset: Int,
            mediaType: String,
            zoom: Float = 1f,
            sentenceIndex: Int = 0,
            scrollY: Int = 0,
        ): Locator {
            val page = pageIndex.coerceAtLeast(0)
            return Locator(
                href = pageHref(page),
                type = mediaType,
                position = page + 1,
                extras = mapOf(
                    PAGE_INDEX to page.toString(),
                    IN_PAGE_OFFSET to inPageOffset.coerceAtLeast(0).toString(),
                    CHAR_OFFSET to inPageOffset.coerceAtLeast(0).toString(),
                    SENTENCE_INDEX to sentenceIndex.coerceAtLeast(0).toString(),
                    ZOOM to zoom.coerceIn(1f, 4f).toString(),
                    SCROLL_Y to scrollY.coerceAtLeast(0).toString(),
                ),
            )
        }

        fun parse(json: String): Locator? = LocatorJson.read(json)
    }
}

fun BookFormat.isFixedPage(): Boolean = when (this) {
    BookFormat.PDF, BookFormat.DJVU, BookFormat.CBZ, BookFormat.CBR, BookFormat.SCANNED_IMAGES -> true
    else -> false
}

fun BookFormat.placeMediaType(): String = when (this) {
    BookFormat.PDF -> "application/pdf"
    BookFormat.DJVU -> "image/vnd.djvu"
    BookFormat.CBZ -> "application/vnd.comicbook+zip"
    BookFormat.CBR -> "application/x-cbr"
    BookFormat.SCANNED_IMAGES -> "image/jpeg"
    BookFormat.EPUB -> "application/xhtml+xml"
    else -> "application/xhtml+xml"
}

/** A window of the resource text around [offset], used as the Locator text context. */
object LocatorText {
    const val CONTEXT = 32

    data class Pieces(val before: String?, val highlight: String?, val after: String?)

    fun at(text: String, offset: Int): Pieces {
        if (text.isEmpty()) return Pieces(null, null, null)
        val i = offset.coerceIn(0, text.lastIndex)
        val before = text.substring((i - CONTEXT).coerceAtLeast(0), i).ifEmpty { null }
        val highlightEnd = (i + 16).coerceAtMost(text.length)
        val highlight = text.substring(i, highlightEnd).ifEmpty { null }
        val after = text.substring(highlightEnd, (highlightEnd + CONTEXT).coerceAtMost(text.length)).ifEmpty { null }
        return Pieces(before, highlight, after)
    }
}
