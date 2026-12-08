// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WordTimingEstimatorTest {
    @Test fun characterFallbackStillSplitsProportionally() {
        val t = WordTimingEstimator.estimate("a bbb", 600)
        assertEquals(listOf(0L, 200L), t.map { it.startFrame })
        assertEquals("bbb", "a bbb".substring(t[1].range.start, t[1].range.end))
        assertEquals(600L, t.last().endFrame)
    }

    @Test fun characterFallbackHandlesEmptyText() {
        assertTrue(WordTimingEstimator.estimate("   ", 100).isEmpty())
    }

    @Test fun phonemeWeightsAllocateFramesByTokenCount() {
        val t = WordTimingEstimator.estimateByPhonemes("a bbb", 400, listOf(1, 3))
        assertEquals(listOf(0L, 100L), t.map { it.startFrame })
        assertEquals(listOf(100L, 400L), t.map { it.endFrame })
        assertEquals(listOf(1, 3), t.map { it.phonemeCount })
    }

    @Test fun vowelClusterCodepointCountsAsOneToken() {
        val phones = listOf("h \uE000", "ð ɛ ɹ")
        assertEquals(2, WordTimingEstimator.phonemeTokenCount(phones[0]))
        assertEquals(3, WordTimingEstimator.phonemeTokenCount(phones[1]))
        val t = WordTimingEstimator.estimateByPhonemeStrings("hi there", 500, phones)
        assertEquals(listOf(0L, 200L), t.map { it.startFrame })
        assertEquals(500L, t.last().endFrame)
    }

    @Test fun zeroPhonemeCountStillGetsWeightOne() {
        val t = WordTimingEstimator.estimateByPhonemes("a b", 200, listOf(0, 1))
        assertEquals(listOf(0L, 100L), t.map { it.startFrame })
        assertEquals(listOf(1, 1), t.map { it.phonemeCount })
    }

    @Test fun mismatchedCountsThrow() {
        assertThrows(IllegalArgumentException::class.java) {
            WordTimingEstimator.estimateByPhonemes("one two", 100, listOf(1))
        }
    }

    @Test fun timingMapLooksUpWordByFrameAndOffset() {
        val map = WordTimingEstimator.timingMap("u1", "one two", 22050, 100, listOf(1, 1))
        assertEquals("one", map.text.substring(map.wordAtFrame(0)!!.range.start, map.wordAtFrame(0)!!.range.end))
        assertEquals("two", map.text.substring(map.wordAtFrame(99)!!.range.start, map.wordAtFrame(99)!!.range.end))
        assertEquals(map.words.last(), map.wordAtFrame(100))
        assertNull(map.wordAtFrame(-1))
        assertEquals(map.words[0], map.wordAtOffset(0))
        assertEquals(map.words[1], map.wordAtOffset(4))
        assertEquals(null, map.wordAtOffset(3))
        assertEquals(map.words[1].range.start, WordTimingEstimator.wordStartAt(map.text, 3))
    }

    @Test fun aShortPrefixDoesNotPullTheLastWordForward() {
        val text = "word ".repeat(80).trim()
        val frames = 22_050L
        val timeline = WordTimingEstimator.timelineForPrefix(22_050, text, frames)
        assertTrue(timeline > frames * 4)
        val counts = List(WordTimingEstimator.words(text).size) { 1 }
        val map = WordTimingEstimator.timingMap("u", text, 22_050, timeline, counts)
        assertTrue(map.words.last().startFrame > frames)
        val early = map.wordAtFrame(frames / 2)!!
        assertTrue(early.range.start < text.length / 5)
        assertTrue(WordTimingEstimator.rangesAreCompressed(80, frames, 22_050))
        assertFalse(WordTimingEstimator.rangesAreCompressed(12, frames * 4, 22_050))
        assertFalse(WordTimingEstimator.rangesAreCompressed(8, 1_000, 22_050))
    }

    @Test fun negativeFramesRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            WordTimingEstimator.estimate("a", -1)
        }
    }
}
