// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.SeekTo
import app.ebook.core.text.SpokenDisplayMap
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The fake clock only moves the AudioTrack timestamp. The fake engine records the one [SeekTo].
 * Highlight position is the frame the timestamp reports, not a fraction of wall time.
 */
class PlaybackHighlightTest {
    private class FakeClock(var nanos: Long = 0L) {
        fun advanceMs(ms: Long) {
            nanos += ms * 1_000_000L
        }
    }

    private class FakeEngine {
        val seeks = mutableListOf<SeekTo>()
        var playhead = 0L
        var playing = true
        fun seekTo(target: SeekTo) {
            seeks += target
            playhead = target.frame ?: 0L
        }
    }

    @Test fun theTimestampMovesTheTintAndTheLineBandTogether() {
        val display = "See 42 now.\nNext line."
        val map = SpokenDisplayMap.of(display)
        val first = map.spoken.substringBefore('\n').let { if (map.spoken.contains('\n')) it else map.spoken.substringBefore('.') + "." }
        val spokenFirst = "See forty-two now."
        assertEquals(spokenFirst, map.spoken.substring(0, spokenFirst.length))
        val anchor = SentenceAnchor(0, startFrame = 0L, frameCount = 1_000L, spokenStart = 0, spoken = spokenFirst)
        val clock = FakeClock()
        val stampNanos = clock.nanos
        clock.advanceMs(400)
        val playhead = PlaybackHighlight.framesPresented(0L, stampNanos, clock.nanos, sampleRateHz = 1_000)
        assertEquals(400L, playhead)
        val mark = PlaybackHighlight.at(playhead, playing = true, listOf(anchor), map, display)
        val word = display.substring(mark!!.word.start, mark.word.end)
        assertEquals("42", word)
        assertEquals(mark.word, mark.line.let { mark.word })
        assertEquals("See 42 now.", display.substring(mark.line.start, mark.line.end))
        assertEquals("See 42 now.", display.substring(mark.sentence.start, mark.sentence.end))
    }

    @Test fun aSentenceStartIsItsPlaybackFrameNotAChapterFraction() {
        val display = "One. Two."
        val map = SpokenDisplayMap.of(display)
        val anchors = listOf(
            SentenceAnchor(0, 0L, 100L, 0, "One."),
            SentenceAnchor(1, 100L, 100L, map.spoken.indexOf("Two."), "Two."),
        )
        val early = PlaybackHighlight.at(10L, true, anchors, map, display)!!
        assertEquals(0, early.sentenceIndex)
        assertEquals("One.", display.substring(early.sentence.start, early.sentence.end))
        val atSecond = PlaybackHighlight.at(100L, true, anchors, map, display)!!
        assertEquals(1, atSecond.sentenceIndex)
        assertEquals("Two.", display.substring(atSecond.word.start, atSecond.word.end))
    }

    @Test fun pauseSeekAndSpeedKeepTheSameDisplayWord() {
        val display = "Alpha beta."
        val map = SpokenDisplayMap.of(display)
        val anchor = SentenceAnchor(0, 0L, 100L, 0, map.spoken)
        val playing = PlaybackHighlight.at(60L, true, listOf(anchor), map, display)!!
        assertEquals("beta.", display.substring(playing.word.start, playing.word.end))
        val paused = PlaybackHighlight.at(90L, playing = false, listOf(anchor), map, display, held = playing)
        assertEquals(playing, paused)
        val engine = FakeEngine()
        engine.seekTo(SeekTo(sentenceIndex = 0, spokenOffset = map.spoken.indexOf("beta"), frame = 50L))
        assertEquals(listOf(SeekTo(0, map.spoken.indexOf("beta"), 50L)), engine.seeks)
        val afterSeek = PlaybackHighlight.at(engine.playhead, true, listOf(anchor), map, display)!!
        assertEquals(playing.word, afterSeek.word)
        assertEquals(playing.line, afterSeek.line)
        val atSpeed = PlaybackHighlight.at(10L, true, listOf(anchor), map, display, speed = 2f)!!
        assertEquals("Alpha", display.substring(atSpeed.word.start, atSpeed.word.end))
        assertEquals(playing, PlaybackHighlight.at(90L, playing = false, listOf(anchor), map, display, held = playing))
    }

    @Test fun thePlayheadResyncsToTheSentenceItIsActuallyIn() {
        val display = "First line.\nSecond line stays."
        val map = SpokenDisplayMap.of(display)
        val first = "First line."
        val second = "Second line stays."
        val anchors = listOf(
            SentenceAnchor(0, startFrame = 0L, frameCount = 1_000L, spokenStart = 0, spoken = first),
            SentenceAnchor(1, startFrame = 1_000L, frameCount = 1_000L, spokenStart = first.length + 1, spoken = second),
        )
        val mark = PlaybackHighlight.at(1_500L, playing = true, anchors, map, display)!!
        assertEquals(1, mark.sentenceIndex)
        assertEquals(second, display.substring(mark.line.start, mark.line.end))
        assertEquals(second, display.substring(mark.sentence.start, mark.sentence.end))
        assertEquals(
            mark.sentence.start,
            HighlightSync.displayOffset(mark.sentence.start, mark.sentence.end, wordStart = 0),
        )
        assertEquals(
            mark.word.start,
            HighlightSync.displayOffset(mark.sentence.start, mark.sentence.end, mark.word.start),
        )
    }
}
