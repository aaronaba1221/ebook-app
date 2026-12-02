// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.TextRange
import app.ebook.tts.WordTimingEstimator

/**
 * Samples that have been handed to the track, in track-absolute frames.
 * A seek, skip, or flush calls [reset]. Later clauses and the next sentence
 * call [append] or [extendTail]. The playhead is never taken from how far
 * the writer has committed.
 */
class PlaybackTimeline {
    data class Segment(
        val sentenceIndex: Int,
        val utteranceId: String,
        val sentence: TextRange,
        val absStart: Long,
        val frameCount: Long,
        /** Sentence-local frame that lines up with [absStart]. */
        val timingOrigin: Long,
        val sampleRateHz: Int,
        val words: List<WordTimingEstimator.TimedWord>,
    )

    data class Hit(
        val segment: Segment,
        val localFrame: Long,
        val word: WordTimingEstimator.TimedWord?,
    )

    private val segments = ArrayList<Segment>()
    private var cursor: Long = 0L

    var generation: Int = 0
        private set

    val lastSentenceIndex: Int? get() = segments.lastOrNull()?.sentenceIndex

    fun isEmpty(): Boolean = segments.isEmpty()

    fun contains(sentenceIndex: Int): Boolean = segments.any { it.sentenceIndex == sentenceIndex }

    fun reset(base: Long) {
        segments.clear()
        cursor = base
        generation++
    }

    fun append(
        sentenceIndex: Int,
        utteranceId: String,
        sentence: TextRange,
        frameCount: Long,
        timingOrigin: Long,
        sampleRateHz: Int,
        words: List<WordTimingEstimator.TimedWord>,
    ) {
        val frames = frameCount.coerceAtLeast(0L)
        segments += Segment(
            sentenceIndex = sentenceIndex,
            utteranceId = utteranceId,
            sentence = sentence,
            absStart = cursor,
            frameCount = frames,
            timingOrigin = timingOrigin,
            sampleRateHz = sampleRateHz,
            words = words,
        )
        cursor += frames
    }

    /** More samples of the sentence already at the tail. Replaces that sentence's word table. */
    fun extendTail(addedFrames: Long, words: List<WordTimingEstimator.TimedWord>) {
        val index = segments.lastIndex
        if (index < 0 || addedFrames <= 0L) return
        val tail = segments[index]
        segments[index] = tail.copy(frameCount = tail.frameCount + addedFrames, words = words)
        cursor += addedFrames
    }

    fun locate(playheadFrame: Long): Hit? {
        if (segments.isEmpty()) return null
        val frame = playheadFrame.coerceAtLeast(0L)
        val segment = segmentAt(frame)
        val into = (frame - segment.absStart).coerceIn(0L, segment.frameCount.coerceAtLeast(0L))
        val local = segment.timingOrigin + into
        return Hit(segment, local, wordAt(segment.words, local))
    }

    private fun segmentAt(frame: Long): Segment {
        var lo = 0
        var hi = segments.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val segment = segments[mid]
            val end = segment.absStart + segment.frameCount
            when {
                frame < segment.absStart -> hi = mid - 1
                frame >= end && segment.frameCount > 0L -> lo = mid + 1
                else -> return segment
            }
        }
        return if (frame >= segments.last().absStart) segments.last() else segments.first()
    }

    private fun wordAt(words: List<WordTimingEstimator.TimedWord>, frame: Long): WordTimingEstimator.TimedWord? {
        if (words.isEmpty() || frame < 0L) return null
        var lo = 0
        var hi = words.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val word = words[mid]
            when {
                frame < word.startFrame -> hi = mid - 1
                frame >= word.endFrame && mid != words.lastIndex -> lo = mid + 1
                else -> return word
            }
        }
        return words.lastOrNull { frame >= it.startFrame } ?: words.first()
    }
}
