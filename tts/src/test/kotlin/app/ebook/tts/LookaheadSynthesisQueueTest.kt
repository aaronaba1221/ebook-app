// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import app.ebook.tts.playback.LookaheadSynthesisQueue
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.SynthesisQueueEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LookaheadSynthesisQueueTest {

    private class FakeEngine(
        private val pcm: Map<String, ShortArray>,
        private val failIds: Set<String> = emptySet(),
    ) : SpeechEngine {
        override val id = "fake"
        override val displayName = "fake"
        override val isSyntheticVoice = true
        override val producesPcm = true
        override suspend fun isAvailable() = true
        override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
            emit(SpeechEvent.Started(request.utteranceId))
            if (request.utteranceId in failIds) {
                emit(SpeechEvent.Failed(request.utteranceId, "boom"))
                return@flow
            }
            val samples = pcm[request.utteranceId] ?: ShortArray(0)
            emit(SpeechEvent.Audio(request.utteranceId, samples, sampleRateHz = 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        override fun close() = Unit
    }

    private fun sentence(index: Int, id: String, text: String, phones: List<Int> = emptyList()) =
        QueuedSentence(index, SpeechRequest(id, text), TextRange(0, text.length), phones)

    @Test fun emitsReadyItemsInOrderWithPhonemeTiming() = runTest {
        val engine = FakeEngine(mapOf("a" to ShortArray(100), "b" to ShortArray(200)))
        val q = LookaheadSynthesisQueue(engine)
        val events = q.enqueue(
            listOf(
                sentence(0, "a", "hi there", listOf(2, 3)),
                sentence(1, "b", "ok", listOf(1)),
            ),
        ).toList()
        assertEquals(2, events.size)
        val first = (events[0] as SynthesisQueueEvent.Ready).item
        val second = (events[1] as SynthesisQueueEvent.Ready).item
        assertEquals(100, first.pcm.size)
        assertEquals(200, second.pcm.size)
        assertEquals(22_050, first.sampleRateHz)
        assertEquals(listOf(0L, 40L), first.timing.words.map { it.startFrame })
        assertEquals(100L, first.timing.words.last().endFrame)
    }

    @Test fun failedSentenceEmitsFailedAndContinues() = runTest {
        val engine = FakeEngine(mapOf("b" to ShortArray(10)), failIds = setOf("a"))
        val events = LookaheadSynthesisQueue(engine).enqueue(
            listOf(sentence(0, "a", "nope"), sentence(1, "b", "ok", listOf(1))),
        ).toList()
        assertTrue(events[0] is SynthesisQueueEvent.Failed)
        assertEquals("a", (events[0] as SynthesisQueueEvent.Failed).utteranceId)
        assertTrue(events[1] is SynthesisQueueEvent.Ready)
    }

    @Test fun cancelFromDropsLaterSentences() = runTest {
        val engine = FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4), "c" to ShortArray(4)))
        val q = LookaheadSynthesisQueue(engine)
        val events = mutableListOf<SynthesisQueueEvent>()
        q.enqueue(
            listOf(sentence(0, "a", "one", listOf(1)), sentence(1, "b", "two", listOf(1)), sentence(2, "c", "three", listOf(1))),
        ).collect { ev ->
            events += ev
            if (ev is SynthesisQueueEvent.Ready && ev.item.sentence.index == 0) q.cancelFrom(1)
        }
        assertEquals(1, events.size)
        assertEquals(0, (events[0] as SynthesisQueueEvent.Ready).item.sentence.index)
    }

    @Test fun lookaheadOfOneDoesNotSynthesizeASecondSentenceAhead() = runTest {
        val started = mutableListOf<String>()
        val holdFirst = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(
            mapOf("a" to ShortArray(4), "b" to ShortArray(4), "c" to ShortArray(4)),
        ) {
            override fun speak(request: SpeechRequest) = flow {
                started += request.utteranceId
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine, lookahead = 1)
        val job = launch {
            q.enqueue(
                listOf(
                    sentence(0, "a", "one", listOf(1)),
                    sentence(1, "b", "two", listOf(1)),
                    sentence(2, "c", "three", listOf(1)),
                ),
            ).collect { ev ->
                if (ev is SynthesisQueueEvent.Ready && ev.item.sentence.index == 0) {
                    holdFirst.await()
                }
            }
        }
        yield()
        testScheduler.runCurrent()
        assertEquals(listOf("a", "b"), started)
        holdFirst.complete(Unit)
        job.join()
        assertEquals(listOf("a", "b", "c"), started)
    }

    @Test fun prefetchDisabledDoesNotSynthesizeAheadWhileTheCurrentItemIsHeld() = runTest {
        val started = mutableListOf<String>()
        val holdFirst = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(
            mapOf("a" to ShortArray(4), "b" to ShortArray(4), "c" to ShortArray(4)),
        ) {
            override fun speak(request: SpeechRequest) = flow {
                started += request.utteranceId
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine, lookahead = 1, prefetchEnabled = { false })
        val job = launch {
            q.enqueue(
                listOf(
                    sentence(0, "a", "one", listOf(1)),
                    sentence(1, "b", "two", listOf(1)),
                    sentence(2, "c", "three", listOf(1)),
                ),
            ).collect { ev ->
                if (ev is SynthesisQueueEvent.Ready && ev.item.sentence.index == 0) {
                    holdFirst.await()
                }
            }
        }
        yield()
        testScheduler.runCurrent()
        assertEquals(listOf("a"), started)
        holdFirst.complete(Unit)
        job.join()
        assertEquals(listOf("a", "b", "c"), started)
    }

    @Test fun cancelFromDuringSynthesisDropsTheCurrentSentence() = runTest {
        val startedSecond = CompletableDeferred<Unit>()
        val afterCancel = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(emptyMap()) {
            override fun speak(request: SpeechRequest) = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "b") {
                    startedSecond.complete(Unit)
                    // cancelFrom is observed on the next engine event, not mid-hang.
                    afterCancel.await()
                }
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine, lookahead = 1)
        val events = mutableListOf<SynthesisQueueEvent>()
        val job = launch {
            q.enqueue(
                listOf(sentence(0, "a", "one", listOf(1)), sentence(1, "b", "two", listOf(1)), sentence(2, "c", "three", listOf(1))),
            ).collect { events += it }
        }
        startedSecond.await()
        q.cancelFrom(1)
        afterCancel.complete(Unit)
        job.join()
        assertEquals(1, events.size)
        assertEquals(0, (events[0] as SynthesisQueueEvent.Ready).item.sentence.index)
    }

    @Test fun mismatchedPhonemeCountsEmitFailedAndContinue() = runTest {
        val engine = FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4)))
        val events = LookaheadSynthesisQueue(engine).enqueue(
            listOf(sentence(0, "a", "one two", listOf(1)), sentence(1, "b", "ok", listOf(1))),
        ).toList()
        assertTrue(events[0] is SynthesisQueueEvent.Failed)
        assertTrue(events[1] is SynthesisQueueEvent.Ready)
    }

    @Test fun secondConcurrentCollectorFailsFast() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(mapOf("a" to ShortArray(4))) {
            override fun speak(request: SpeechRequest) = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                entered.complete(Unit)
                release.await()
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine)
        val first = launch {
            q.enqueue(listOf(sentence(0, "a", "one", listOf(1)))).collect { }
        }
        entered.await()
        val error = runCatching {
            q.enqueue(listOf(sentence(1, "b", "two", listOf(1)))).toList()
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException, "was $error")
        assertTrue(error!!.message!!.contains("only one enqueue() collection"))
        release.complete(Unit)
        first.join()
    }

    @Test fun aNewCollectionIsAllowedAfterThePreviousOneCompletes() = runTest {
        val q = LookaheadSynthesisQueue(FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4))))
        val first = q.enqueue(listOf(sentence(0, "a", "one", listOf(1)))).toList()
        assertTrue(first.single() is SynthesisQueueEvent.Ready)
        val second = q.enqueue(listOf(sentence(0, "b", "two", listOf(1)))).toList()
        assertTrue(second.single() is SynthesisQueueEvent.Ready)
    }

}
