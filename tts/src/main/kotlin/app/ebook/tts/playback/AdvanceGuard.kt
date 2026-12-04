// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Counts identical sentence transitions. A chapter that ends on an empty or
 * punctuation-only item used to bounce the media id forever. After [limit]
 * repeats the playback stops instead of publishing another state.
 */
internal class AdvanceGuard(private val limit: Int = LIMIT) {
    private var from = Int.MIN_VALUE
    private var to = Int.MIN_VALUE
    private var count = 0

    fun repeated(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex == from && toIndex == to) {
            count++
        } else {
            from = fromIndex
            to = toIndex
            count = 1
        }
        return count >= limit
    }

    fun reset() {
        from = Int.MIN_VALUE
        to = Int.MIN_VALUE
        count = 0
    }

    companion object {
        const val LIMIT = 4
    }
}
