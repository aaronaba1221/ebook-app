// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange

/**
 * Character-proportional word timing fallback, used when the forced aligner (sherpa ForcedAligner) gives nothing:
 * each word gets a share of [totalFrames] proportional to its length plus one trailing gap char.
 */
object WordTimingEstimator {
    data class Timed(val range: TextRange, val startFrame: Long)

    fun words(text: String): List<TextRange> =
        Regex("""\S+""").findAll(text).map { TextRange(it.range.first, it.range.last + 1) }.toList()

    fun estimate(text: String, totalFrames: Long): List<Timed> {
        require(totalFrames >= 0) { "totalFrames must be >= 0" }
        val words = words(text)
        if (words.isEmpty()) return emptyList()
        val weights = words.map { it.length + 1L }
        val total = weights.sum()
        var acc = 0L
        return words.mapIndexed { i, w ->
            Timed(w, totalFrames * acc / total).also { acc += weights[i] }
        }
    }
}
