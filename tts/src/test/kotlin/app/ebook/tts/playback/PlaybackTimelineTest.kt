// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.TextRange
import app.ebook.tts.WordTimingEstimator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Fake track: a playhead the test moves by hand. Fake clock: the test decides
 * when a tick runs, and a pause tick does not move the followed word.
 */
class PlaybackTimelineTest {
    private val timeline = PlaybackTimeline()
    private var playhead = 0L
    private var followed: WordTimingEstimator.TimedWord? = null
    private var followedSentence = -1

    @Test fun pauseKeepsTheWordWhileTheFakeTrackMoves() {
        timeline.append(sentence(0, 100, words(0, 40, 100)))
        tick(playing = true)
        assertEquals(0, followedSentence)
        assertEquals(0L, followed!!.startFrame)
        playhead = 80
        tick(playing = false)
        assertEquals(0L, followed!!.startFrame)
        tick(playing = true)
        assertEquals(40L, followed!!.startFrame)
    }

    @Test fun seekResetsTheBaseAndTheHighlightFollowsTheNewRange() {
        timeline.append(sentence(0, 100, words(0, 50, 100)))
        playhead = 60
        tick(playing = true)
        assertEquals(50L, followed!!.startFrame)
        val generation = timeline.generation
        timeline.reset(20)
        timeline.append(sentence(0, 80, words(0, 50, 100), origin = 20))
        playhead = 20
        tick(playing = false, force = true)
        assertEquals(generation + 1, timeline.generation)
        assertEquals(0, followedSentence)
        assertEquals(0L, followed!!.startFrame)
    }

    @Test fun underrunStaysOnTheLastWord() {
        timeline.append(sentence(0, 30, words(0, 10, 30)))
        playhead = 10_000
        tick(playing = true)
        assertEquals(0, followedSentence)
        assertEquals(10L, followed!!.startFrame)
        assertEquals(30L, timeline.locate(playhead)!!.localFrame)
    }

    @Test fun multiClauseSentenceGrowsOneSegment() {
        timeline.append(sentence(0, 10, words(0, 10)))
        timeline.extendTail(6, words(0, 10, 16))
        playhead = 12
        tick(playing = true)
        assertEquals(0, followedSentence)
        assertEquals(10L, followed!!.startFrame)
        assertEquals(0, timeline.generation)
    }

    @Test fun playheadPicksTheSentenceWhoseSamplesContainIt() {
        timeline.append(sentence(0, 100, words(0, 100)))
        timeline.append(sentence(1, 50, words(0, 50)))
        assertEquals(0, timeline.locate(99)!!.segment.sentenceIndex)
        assertEquals(1, timeline.locate(100)!!.segment.sentenceIndex)
        assertEquals(40, timeline.locate(140)!!.localFrame)
    }

    @Test fun emptyTimelineHasNoWord() {
        assertNull(timeline.locate(0))
        tick(playing = true)
        assertNull(followed)
    }

    private fun tick(playing: Boolean, force: Boolean = false) {
        if (!playing && !force) return
        val hit = timeline.locate(playhead) ?: return
        followed = hit.word
        followedSentence = hit.segment.sentenceIndex
    }

    private fun sentence(
        index: Int,
        frames: Long,
        words: List<WordTimingEstimator.TimedWord>,
        origin: Long = 0L,
    ) = Append(
        index = index,
        frames = frames,
        origin = origin,
        words = words,
    )

    private fun PlaybackTimeline.append(spec: Append) {
        append(
            sentenceIndex = spec.index,
            utteranceId = "u${spec.index}",
            sentence = TextRange(0, 8),
            frameCount = spec.frames,
            timingOrigin = spec.origin,
            sampleRateHz = 22_050,
            words = spec.words,
        )
    }

    private fun words(vararg starts: Long): List<WordTimingEstimator.TimedWord> {
        val end = starts.last()
        return starts.dropLast(1).mapIndexed { index, start ->
            WordTimingEstimator.TimedWord(
                range = TextRange(index * 2, index * 2 + 1),
                startFrame = start,
                endFrame = starts[index + 1],
                phonemeCount = 1,
            )
        }.ifEmpty {
            listOf(WordTimingEstimator.TimedWord(TextRange(0, 1), 0, end, 1))
        }
    }

    private data class Append(
        val index: Int,
        val frames: Long,
        val origin: Long,
        val words: List<WordTimingEstimator.TimedWord>,
    )
}
