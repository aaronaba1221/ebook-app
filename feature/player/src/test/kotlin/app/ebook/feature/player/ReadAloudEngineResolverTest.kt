// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadAloudEngineResolverTest {

    @Test fun disabledBundledVoiceUsesSystemTts() = runTest {
        var ownerBuilt = 0
        val system = FakeEngine("system", available = true)
        val selection = ReadAloudEngineResolver.resolve(
            useBundledVoice = false,
            ownerFactory = { ownerBuilt++; error("owner factory must not run") },
            systemFactory = { system },
        )
        assertEquals("system", selection.engine.id)
        assertFalse(selection.ownerVoiceAvailable)
        assertEquals(0, ownerBuilt)
        assertEquals(system, selection.engine)
    }

    @Test fun unavailableOwnerVoiceFallsBackToSystemTts() = runTest {
        val owner = FakeEngine("owner-voice", available = false)
        val system = FakeEngine("system", available = true)
        val selection = ReadAloudEngineResolver.resolve(
            useBundledVoice = true,
            ownerFactory = { owner },
            systemFactory = { system },
        )
        assertEquals("system", selection.engine.id)
        assertFalse(selection.ownerVoiceAvailable)
        assertTrue(owner.closed, "unavailable owner engine must be closed")
        assertEquals(system, selection.engine)
    }

    @Test fun availableOwnerVoiceIsPreferred() = runTest {
        val owner = FakeEngine("owner-voice", available = true)
        var systemBuilt = 0
        val selection = ReadAloudEngineResolver.resolve(
            useBundledVoice = true,
            ownerFactory = { owner },
            systemFactory = { systemBuilt++; error("system TTS must not start when the owner voice is available") },
        )
        assertEquals("owner-voice", selection.engine.id)
        assertTrue(selection.ownerVoiceAvailable)
        assertEquals(0, systemBuilt)
        assertFalse(owner.closed)
        selection.engine.close()
    }


    @Test fun ownerInitExceptionFallsBackToSystemTts() = runTest {
        val system = FakeEngine("system", available = true)
        val failures = mutableListOf<Throwable>()
        val boom = IllegalStateException("corrupt sidecar")
        val selection = ReadAloudEngineResolver.resolve(
            useBundledVoice = true,
            ownerFactory = { throw boom },
            systemFactory = { system },
            onOwnerInitFailed = { failures.add(it) },
        )
        assertEquals("system", selection.engine.id)
        assertFalse(selection.ownerVoiceAvailable)
        assertEquals(1, failures.size)
        assertEquals(boom, failures.single())
        assertEquals(system, selection.engine)
    }

    private class FakeEngine(
        override val id: String,
        private val available: Boolean,
    ) : SpeechEngine {
        var closed: Boolean = false
        override val displayName: String = id
        override val isSyntheticVoice: Boolean = id != "system"
        override val producesPcm: Boolean = id != "system"
        override suspend fun isAvailable(): Boolean = available
        override fun speak(request: SpeechRequest): Flow<SpeechEvent> = emptyFlow()
        override fun close() {
            closed = true
        }
    }
}
