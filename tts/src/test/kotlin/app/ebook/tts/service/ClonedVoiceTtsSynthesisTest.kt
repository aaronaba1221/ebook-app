// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech
import app.ebook.core.model.TextRange
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClonedVoiceTtsSynthesisTest {

    @Test fun firstClauseIsAudibleBeforeTheNextClauseExists() {
        val callback = RecordingSynthesisCallback(bufferSize = 64)
        var audioCallsAtSecondClause = -1
        val engine = engine { request ->
            emit(SpeechEvent.Started(request.utteranceId))
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(0, 5), 0L))
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(1, 2), 22_050))
            audioCallsAtSecondClause = callback.calls.count { it.startsWith("audioAvailable:") }
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(6, 11), 2L))
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(3, 4), 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello world"), callback) { false }
        assertTrue(audioCallsAtSecondClause >= 1, "was ${callback.calls}")
        assertEquals("start:22050:${android.media.AudioFormat.ENCODING_PCM_16BIT}:1", callback.calls.first())
        assertEquals(1, callback.calls.count { it.startsWith("start:") })
        assertTrue(callback.calls.contains("rangeStart:0:0:5"))
        assertTrue(callback.calls.contains("rangeStart:2:6:11"))
        assertEquals("done", callback.calls.last())
        assertEquals(8, callback.receivedBytes.size)
    }

    @Test fun multiSentenceRangesStayOnTheOutputTimeline() {
        val callback = RecordingSynthesisCallback(bufferSize = 64)
        val engine = engine { request ->
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(0, 5), 0L))
            emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10), 22_050))
            // Next sentence restarts clause frames at 0. The callback frame must not.
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(13, 18), 0L))
            emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10), 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello world. Hello world."), callback) { false }
        assertTrue(callback.calls.contains("rangeStart:0:0:5"), callback.calls.toString())
        assertTrue(callback.calls.contains("rangeStart:10:13:18"), callback.calls.toString())
        assertEquals("done", callback.calls.last())
    }

    @Test fun failureAfterAudioStillErrorsThenDone() {
        val callback = RecordingSynthesisCallback()
        val engine = engine { request ->
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(1), 22_050))
            emit(SpeechEvent.Failed(request.utteranceId, "boom"))
        }
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello"), callback) { false }
        assertTrue(callback.producedAudio)
        assertTrue(callback.calls.contains("error:${TextToSpeech.ERROR_SYNTHESIS}"))
        assertEquals("done", callback.calls.last())
        assertTrue(callback.hasFinished())
    }

    @Test fun exceptionAfterAudioStillErrorsThenDone() {
        val callback = RecordingSynthesisCallback()
        val engine = engine { request ->
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(1), 22_050))
            error("synth blew up")
        }
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello"), callback) { false }
        assertTrue(callback.producedAudio)
        assertTrue(callback.calls.contains("error:${TextToSpeech.ERROR_SYNTHESIS}"))
        assertEquals("done", callback.calls.last())
    }

    @Test fun stopAfterAudioErrorsThenDoneAndDropsTheRest() {
        val callback = RecordingSynthesisCallback()
        var secondClauseRan = false
        val engine = engine { request ->
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(1, 2), 22_050))
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(3), 22_050))
            secondClauseRan = true
            emit(SpeechEvent.Done(request.utteranceId))
        }
        var chunks = 0
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello"), callback) {
            if (!callback.hasStarted()) false else {
                chunks += 1
                chunks > 1
            }
        }
        assertTrue(callback.hasStarted())
        assertTrue(callback.producedAudio)
        assertFalse(callback.calls.any { it.startsWith("error") }, callback.calls.toString())
        assertEquals("done", callback.calls.last())
        assertFalse(secondClauseRan)
    }

    @Test fun audioAvailableStoppedCallsDoneWithoutError() {
        val callback = RecordingSynthesisCallback(audioResult = TextToSpeech.STOPPED)
        val engine = engine { request ->
            emit(SpeechEvent.Audio(request.utteranceId, shortArrayOf(1, 2, 3, 4), 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        ClonedVoiceTtsSynthesis.speak(engine, SpeechRequest("u", "Hello"), callback) { false }
        assertTrue(callback.hasStarted())
        assertFalse(callback.calls.any { it.startsWith("error") }, callback.calls.toString())
        assertEquals("done", callback.calls.last())
    }

    private fun engine(block: suspend kotlinx.coroutines.flow.FlowCollector<SpeechEvent>.(SpeechRequest) -> Unit): SpeechEngine {
        return object : SpeechEngine {
            override val id = "fake"
            override val displayName = "fake"
            override val isSyntheticVoice = true
            override val producesPcm = true
            override suspend fun isAvailable() = true
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow { block(request) }
            override fun close() = Unit
        }
    }
}
