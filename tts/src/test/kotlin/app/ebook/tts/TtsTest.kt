// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.KokoroEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsTest {
    @Test fun estimatorSplitsFramesProportionally() {
        val t = WordTimingEstimator.estimate("a bbb", 600)
        assertEquals(listOf(0L, 200L), t.map { it.startFrame })
        assertEquals("bbb", "a bbb".substring(t[1].range.start, t[1].range.end))
    }

    @Test fun estimatorHandlesEmptyText() {
        assertTrue(WordTimingEstimator.estimate("   ", 100).isEmpty())
    }

    private class Fake(override val id: String, private val ok: Boolean) : SpeechEngine {
        override val displayName = id
        override val isSyntheticVoice = true
        override val producesPcm = true
        override suspend fun isAvailable() = ok
        override fun speak(request: SpeechRequest): Flow<SpeechEvent> = emptyFlow()
        override fun close() = Unit
    }

    @Test fun registryFallsBackToFirstAvailable() = runTest {
        val r = SpeechEngineRegistry(listOf(Fake("owner-voice", false), KokoroEngine(), Fake("system", true)))
        assertEquals("system", r.pick("owner-voice")?.id)
        assertNull(SpeechEngineRegistry(listOf(Fake("x", false))).pick())
    }
}
