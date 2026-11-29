// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(ExperimentalCoroutinesApi::class)
class PollingWordHighlightClockTest {

    private val text = "one two"
    private val timing = WordTimingEstimator.timingMap("u1", text, 22_050, 100, listOf(1, 1))
    // estimateByPhonemes equal weights: word 0 at 0, word 1 at 50, end 100

    private fun snap(
        frame: Long,
        playing: Boolean = true,
        sentenceIndex: Int = 0,
        utteranceId: String = "u1",
    ) = PlayheadSnapshot(
        isPlaying = playing,
        atFrame = frame,
        sentenceIndex = sentenceIndex,
        utteranceId = utteranceId,
        sampleRateHz = 22_050,
        sentence = TextRange(0, text.length),
        timing = timing,
    )

    @Test fun emitsFirstHighlightImmediatelyWithoutWaitingForPollInterval() = runTest {
        val source = MutablePlayhead(snap(0))
        val clock = PollingWordHighlightClock(source, backgroundScope, pollInterval = 50.milliseconds)
        // No advanceTimeBy: construction samples immediately.
        assertEquals(timing.words[0].range, clock.current.value?.word)
        assertEquals(0L, clock.current.value?.atFrame)
        clock.close()
    }

    @Test fun emitsOnWordChangeEveryFiftyMsAndIgnoresSameWordTicks() = runTest {
        val source = MutablePlayhead(snap(0))
        val clock = PollingWordHighlightClock(source, backgroundScope, pollInterval = 50.milliseconds)
        val emitted = mutableListOf<TextRange?>()
        val collect = backgroundScope.launch { clock.highlights.collect { emitted += it.word } }

        runCurrent()
        assertEquals(timing.words[0].range, clock.current.value?.word)
        assertEquals(0L, clock.current.value?.atFrame)

        source.value = snap(20) // still word 0
        advanceTimeBy(50)
        runCurrent()
        assertEquals(0, emitted.size) // same word as the (already-emitted) first highlight

        source.value = snap(50) // word 1
        advanceTimeBy(49)
        runCurrent()
        assertEquals(0, emitted.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(timing.words[1].range, clock.current.value?.word)
        assertEquals(1, emitted.size)
        collect.cancel()
        clock.close()
    }

    @Test fun pauseFreezesHighlightEvenIfPlayheadMoves() = runTest {
        val source = MutablePlayhead(snap(0))
        val clock = PollingWordHighlightClock(source, backgroundScope, pollInterval = 50.milliseconds)
        assertEquals(timing.words[0].range, clock.current.value?.word)

        source.value = snap(50, playing = false)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(timing.words[0].range, clock.current.value?.word)
        clock.close()
    }

    @Test fun refreshEmitsImmediatelyOnSeekToANewWord() = runTest {
        val source = MutablePlayhead(snap(0))
        val clock = PollingWordHighlightClock(source, backgroundScope, pollInterval = 50.milliseconds)
        assertEquals(timing.words[0].range, clock.current.value?.word)

        source.value = snap(50)
        clock.refresh()
        assertEquals(timing.words[1].range, clock.current.value?.word)
        clock.close()
    }

    @Test fun stoppedPlayheadClearsCurrent() = runTest {
        val source = MutablePlayhead(snap(0))
        val clock = PollingWordHighlightClock(source, backgroundScope, pollInterval = 50.milliseconds)
        assertEquals(timing.words[0].range, clock.current.value?.word)
        source.value = null
        clock.refresh()
        assertNull(clock.current.value)
        clock.close()
    }

    private class MutablePlayhead(var value: PlayheadSnapshot?) : PlayheadSource {
        override fun snapshot(): PlayheadSnapshot? = value
    }
}
