// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange

/**
 * Builds a per-word map from character offsets (half-open UTF-16 into [text]) to PCM sample frames.
 *
 * Primary rule (product decision: no MFA, and sherpa-onnx 2.0.3's Kotlin API does not expose word
 * timings): weight each word by its **phoneme token count**. Tokens are whitespace-separated in the
 * lexicon / g2p_en output; Piper vowel clusters mapped to U+E000..U+E004 count as one token each.
 *
 * The character-length fallback remains for when the frontend has not yet produced phones (tests,
 * system-TTS path without a lexicon lookup).
 *
 * All frame math is integer: `startFrame = totalFrames * acc / totalWeight`. The last word's
 * [TimedWord.endFrame] is always [totalFrames] so the map covers the whole utterance.
 */
object WordTimingEstimator {
    data class TimedWord(
        val range: TextRange,
        val startFrame: Long,
        val endFrame: Long,
        val phonemeCount: Int,
    )

    /**
     * Timing map for one synthesised sentence. [words] is in source order; [totalFrames] is the PCM
     * frame count at [sampleRateHz] (mono).
     */
    data class TimingMap(
        val utteranceId: String,
        val text: String,
        val sampleRateHz: Int,
        val totalFrames: Long,
        val words: List<TimedWord>,
    ) {
        fun wordAtFrame(frame: Long): TimedWord? {
            if (words.isEmpty() || frame < 0) return null
            return words.lastOrNull { frame >= it.startFrame && (frame < it.endFrame || it === words.last()) }
        }

        fun wordAtOffset(offset: Int): TimedWord? = words.firstOrNull { offset in it.range }

        /**
         * Word that contains [offset], or the next word when [offset] lands on whitespace.
         * Returns null only when [words] is empty.
         */
        fun wordAtOrAfter(offset: Int): TimedWord? {
            wordAtOffset(offset)?.let { return it }
            return words.firstOrNull { it.range.start >= offset } ?: words.lastOrNull()
        }
    }

    /**
     * How long the whole sentence will be, from the bytes received so far.
     * Spreading every word across a short prefix runs the highlight to the
     * end of the sentence while the voice is still on the first line.
     * About fourteen characters a second.
     */
    fun timelineForPrefix(sampleRateHz: Int, text: String, bufferedFrames: Long): Long {
        val chars = text.count { !it.isWhitespace() }.coerceAtLeast(1)
        val perChar = (sampleRateHz / 14).coerceAtLeast(1).toLong()
        return maxOf(bufferedFrames, chars * perChar)
    }

    /** True when the reported words are packed tighter than speech. */
    fun rangesAreCompressed(wordCount: Int, frames: Long, sampleRateHz: Int): Boolean {
        if (wordCount < 24 || frames <= 0 || sampleRateHz <= 0) return false
        return frames / wordCount < sampleRateHz * 0.08
    }

    fun words(text: String): List<TextRange> =
        Regex("""\S+""").findAll(text).map { TextRange(it.range.first, it.range.last + 1) }.toList()

    /** Start of the word at [offset], or the next word when [offset] is whitespace. */
    fun wordStartAt(text: String, offset: Int): Int {
        val found = words(text)
        if (found.isEmpty()) return offset.coerceIn(0, text.length)
        found.firstOrNull { offset in it }?.let { return it.start }
        return (found.firstOrNull { it.start >= offset } ?: found.last()).start
    }

    /**
     * Count phoneme tokens in a lexicon / g2p string. Tokens are split on whitespace; empty input is 0.
     */
    fun phonemeTokenCount(phonemes: String): Int =
        phonemes.trim().split(Regex("""\s+""")).count { it.isNotEmpty() }

    /**
     * Character-proportional fallback: each word's weight is its UTF-16 length plus one (a stand-in
     * for the following gap). Prefer [estimateByPhonemes] in the read-aloud pipeline.
     */
    fun estimate(text: String, totalFrames: Long): List<TimedWord> {
        val ranges = words(text)
        val weights = ranges.map { it.length + 1L }
        return allocate(ranges, weights, weights.map { it.toInt() }, totalFrames)
    }

    /**
     * Phoneme-weighted estimate. [phonemeCounts] must have one entry per whitespace-delimited word
     * in [text]. A count of 0 is treated as weight 1 so a word still occupies some audio.
     */
    fun estimateByPhonemes(text: String, totalFrames: Long, phonemeCounts: List<Int>): List<TimedWord> {
        val ranges = words(text)
        require(phonemeCounts.size == ranges.size) {
            "phonemeCounts.size (${phonemeCounts.size}) must equal word count (${ranges.size})"
        }
        val weights = phonemeCounts.map { maxOf(1, it).toLong() }
        return allocate(ranges, weights, phonemeCounts.map { maxOf(1, it) }, totalFrames)
    }

    fun estimateByPhonemeStrings(text: String, totalFrames: Long, phonemeStrings: List<String>): List<TimedWord> =
        estimateByPhonemes(text, totalFrames, phonemeStrings.map { phonemeTokenCount(it) })

    fun timingMap(
        utteranceId: String,
        text: String,
        sampleRateHz: Int,
        totalFrames: Long,
        phonemeCounts: List<Int>,
    ): TimingMap = TimingMap(
        utteranceId = utteranceId,
        text = text,
        sampleRateHz = sampleRateHz,
        totalFrames = totalFrames,
        words = estimateByPhonemes(text, totalFrames, phonemeCounts),
    )

    private fun allocate(
        ranges: List<TextRange>,
        weights: List<Long>,
        reportedCounts: List<Int>,
        totalFrames: Long,
    ): List<TimedWord> {
        require(totalFrames >= 0) { "totalFrames must be >= 0" }
        if (ranges.isEmpty()) return emptyList()
        val total = weights.sum()
        require(total > 0) { "total weight must be > 0" }
        var acc = 0L
        return ranges.mapIndexed { i, range ->
            val start = totalFrames * acc / total
            acc += weights[i]
            val end = if (i == ranges.lastIndex) totalFrames else totalFrames * acc / total
            TimedWord(range, start, end, reportedCounts[i])
        }
    }
}
