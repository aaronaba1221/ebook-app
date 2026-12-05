// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Where to paint the highlight from the sentence the audio playhead is in.
 * A word offset from the previous sentence is discarded, so the estimate cannot
 * drift across a sentence boundary.
 */
object HighlightSync {
    fun displayOffset(sentenceStart: Int, sentenceEnd: Int, wordStart: Int?): Int {
        val start = sentenceStart.coerceAtLeast(0)
        val end = sentenceEnd.coerceAtLeast(start)
        if (wordStart == null || wordStart !in start until end) return start
        return wordStart
    }
}
