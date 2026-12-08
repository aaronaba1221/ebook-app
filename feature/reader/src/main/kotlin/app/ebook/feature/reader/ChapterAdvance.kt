// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/** The chapter playback should open after the current one finishes, or null at the end of the book. */
object ChapterAdvance {
    fun next(index: Int, count: Int): Int? = if (index >= 0 && index + 1 < count) index + 1 else null
}

/**
 * What to speak after the sentence that just finished.
 * Index 8 of a longer chapter continues at 9. It does not reload sentence 0.
 * The next chapter starts only when [continueReading] is on and a chapter remains.
 */
object SentenceWindow {
    data class Next(val chapterIndex: Int, val sentenceIndex: Int, val newChapter: Boolean)

    fun advance(
        sentenceIndex: Int,
        sentenceCount: Int,
        chapterIndex: Int,
        chapterCount: Int,
        continueReading: Boolean,
    ): Next? {
        if (sentenceCount <= 0 || sentenceIndex < 0) return null
        val following = sentenceIndex + 1
        if (following < sentenceCount) return Next(chapterIndex, following, newChapter = false)
        if (!continueReading) return null
        val chapter = ChapterAdvance.next(chapterIndex, chapterCount) ?: return null
        return Next(chapter, 0, newChapter = true)
    }
}
