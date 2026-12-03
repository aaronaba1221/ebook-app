// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NarrationGateTest {
    @Test fun aPageTurnNeverStartsSpeech() {
        PageTurn.entries.forEach { turn ->
            assertFalse(NarrationGate.startsSpeech(turn))
        }
        NarrationSource.entries.forEach { source ->
            assertTrue(NarrationGate.startsSpeech(source))
        }
        TurnWhileSpeaking.entries.forEach { turn ->
            assertFalse(NarrationGate.startsSpeech(turn))
        }
    }

    @Test fun theTogglePausesOrSeeksAndAnIdleTurnOnlyMoves() {
        assertEquals(TurnWhileSpeaking.MOVE, NarrationGate.onPageTurn(speaking = false, continueWhenTurning = false))
        assertEquals(TurnWhileSpeaking.MOVE, NarrationGate.onPageTurn(speaking = false, continueWhenTurning = true))
        assertEquals(TurnWhileSpeaking.PAUSE, NarrationGate.onPageTurn(speaking = true, continueWhenTurning = false))
        assertEquals(TurnWhileSpeaking.SEEK, NarrationGate.onPageTurn(speaking = true, continueWhenTurning = true))
        assertEquals(0, NarrationGate.resumeChar(textLength = 40, fraction = 0f))
        assertEquals(20, NarrationGate.resumeChar(textLength = 40, fraction = 0.5f))
    }

    @Test fun thePlayBarSkipsOneSentence() {
        assertEquals(SentenceStep.BACK, NarrationGate.playBar(forward = false))
        assertEquals(SentenceStep.FORWARD, NarrationGate.playBar(forward = true))
    }

    @Test fun aNewNarrationStartCancelsThePreviousOne() {
        val runs = NarrationRuns()
        val first = runs.open()
        assertTrue(runs.isCurrent(first))
        val second = runs.open()
        assertFalse(runs.isCurrent(first))
        assertTrue(runs.isCurrent(second))
        val spoken = mutableListOf<Int>()
        listOf(first, second).forEach { token ->
            if (runs.isCurrent(token)) spoken += token
        }
        assertEquals(listOf(second), spoken)
    }
}
