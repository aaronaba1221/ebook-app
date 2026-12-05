// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Narration for one spine item. [spans] are the pieces of this item only.
 * Offsets in [text] address this chapter, not the whole book.
 */
data class NarrationChapter(
    val id: String,
    val text: String,
    val spans: List<ReadiumSpan> = emptyList(),
)

/**
 * Reads a book one spine item at a time. Only the current item and [lookAhead]
 * following items are kept. Moving on drops the chapter that just finished.
 */
class SpineNarration(
    private var pull: suspend () -> NarrationChapter?,
    private val lookAhead: Int = LOOK_AHEAD,
    private val reopen: (suspend () -> (suspend () -> NarrationChapter?))? = null,
) {
    private val buffer = ArrayDeque<NarrationChapter>()
    private var exhausted = false

    suspend fun start(): NarrationChapter? {
        fill()
        return buffer.firstOrNull()
    }

    fun current(): NarrationChapter? = buffer.firstOrNull()

    suspend fun advance(): NarrationChapter? {
        if (buffer.isNotEmpty()) buffer.removeFirst()
        fill()
        return buffer.firstOrNull()
    }

    /**
     * The next chapter that has something to read. A separator of stars, or an
     * empty spine item between Contents and Chapter I, is not the end of the book.
     */
    suspend fun advanceSpeakable(limit: Int = 8): NarrationChapter? {
        var left = limit
        while (left-- > 0) {
            val next = advance() ?: return null
            if (next.text.any { it.isLetterOrDigit() }) return next
        }
        return null
    }

    /** Position on [id], then the next speakable spine item. */
    suspend fun nextAfter(id: String, limit: Int = 8): NarrationChapter? {
        if (id.isNotEmpty()) focus(id)
        return advanceSpeakable(limit)
    }

    /**
     * Makes [id] the current chapter. Chapters already passed are dropped.
     * An earlier id reopens the book when [reopen] was supplied.
     */
    suspend fun focus(id: String): NarrationChapter? {
        if (id.isEmpty()) return current()
        scan(id)?.let { return it }
        val factory = reopen ?: return current()
        pull = factory()
        buffer.clear()
        exhausted = false
        return scan(id)
    }

    fun retainedChars(): Int = buffer.sumOf { it.text.length }

    private suspend fun scan(id: String): NarrationChapter? {
        fill()
        while (true) {
            if (buffer.any { ResourceRef.same(it.id, id) }) {
                while (!ResourceRef.same(buffer.first().id, id)) buffer.removeFirst()
                fill()
                return buffer.firstOrNull()
            }
            if (exhausted) return null
            if (buffer.isNotEmpty()) buffer.removeFirst()
            fill()
            if (buffer.isEmpty() && exhausted) return null
        }
    }

    private suspend fun fill() {
        val want = lookAhead.coerceAtLeast(0) + 1
        while (buffer.size < want && !exhausted) {
            val chapter = pull()
            if (chapter == null) {
                exhausted = true
                return
            }
            buffer.addLast(chapter)
        }
    }

    companion object {
        const val LOOK_AHEAD = 1
    }
}
