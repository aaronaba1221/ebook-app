// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import app.ebook.tts.engines.TimedSpeechEngine
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.LookaheadSynthesisQueue
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.SynthesisQueueEvent
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runCurrent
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
        val ready = events.filterIsInstance<SynthesisQueueEvent.Ready>()
        assertEquals(2, ready.size)
        val first = ready[0].item
        val second = ready[1].item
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
        assertTrue(events.filterIsInstance<SynthesisQueueEvent.Ready>().any { it.item.sentence.index == 1 })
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
        val ready = events.filterIsInstance<SynthesisQueueEvent.Ready>()
        assertEquals(1, ready.size)
        assertEquals(0, ready[0].item.sentence.index)
        assertTrue(events.none { it is SynthesisQueueEvent.Chunk && it.item.sentence.index != 0 })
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
        assertTrue(events.any { it is SynthesisQueueEvent.Ready && it.item.sentence.index == 0 })
        assertTrue(events.none { eventIndex(it) >= 1 })
    }

    @Test fun mismatchedPhonemeCountsEmitFailedAndContinue() = runTest {
        val engine = FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4)))
        val events = LookaheadSynthesisQueue(engine).enqueue(
            listOf(sentence(0, "a", "one two", listOf(1)), sentence(1, "b", "ok", listOf(1))),
        ).toList()
        assertTrue(events.any { it is SynthesisQueueEvent.Failed && it.utteranceId == "a" })
        assertTrue(events.none { it is SynthesisQueueEvent.Ready && it.item.sentence.index == 0 })
        assertTrue(events.any { it is SynthesisQueueEvent.Ready && it.item.sentence.index == 1 })
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun secondCollectorWaitsUntilTheFirstReleases() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4))) {
            override fun speak(request: SpeechRequest) = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "a") {
                    entered.complete(Unit)
                    release.await()
                }
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine)
        val first = launch {
            q.enqueue(listOf(sentence(0, "a", "one", listOf(1)))).collect { }
        }
        entered.await()
        val second = launch {
            q.enqueue(listOf(sentence(1, "b", "two", listOf(1)))).toList()
        }
        runCurrent()
        assertTrue(second.isActive)
        release.complete(Unit)
        first.join()
        second.join()
    }

    @Test fun cancellingWithoutJoinStillLetsTheNextCollectorStart() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4))) {
            override fun speak(request: SpeechRequest) = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "a") {
                    entered.complete(Unit)
                    release.await()
                }
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine)
        val first = launch {
            q.enqueue(listOf(sentence(0, "a", "one", listOf(1)))).collect { }
        }
        entered.await()
        first.cancel()
        val events = q.enqueue(listOf(sentence(1, "b", "two", listOf(1)))).toList()
        assertTrue(events.any { it is SynthesisQueueEvent.Ready && it.item.sentence.request.utteranceId == "b" })
        release.complete(Unit)
        first.join()
    }

    @Test fun aNewCollectionIsAllowedAfterThePreviousOneCompletes() = runTest {
        val q = LookaheadSynthesisQueue(FakeEngine(mapOf("a" to ShortArray(4), "b" to ShortArray(4))))
        val first = q.enqueue(listOf(sentence(0, "a", "one", listOf(1)))).toList()
        assertEquals(1, first.filterIsInstance<SynthesisQueueEvent.Ready>().size)
        val second = q.enqueue(listOf(sentence(0, "b", "two", listOf(1)))).toList()
        assertEquals(1, second.filterIsInstance<SynthesisQueueEvent.Ready>().size)
    }

    @Test fun firstClauseIsEmittedBeforeTheRestOfTheSentenceExists() = runTest {
        val releaseSecond = CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(emptyMap()) {
            override fun speak(request: SpeechRequest) = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.WordRange(request.utteranceId, TextRange(0, 3), 0L))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(8) { 1 }, 22_050))
                releaseSecond.await()
                emit(SpeechEvent.WordRange(request.utteranceId, TextRange(4, 9), 8L))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(5) { 2 }, 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val q = LookaheadSynthesisQueue(engine)
        val events = mutableListOf<SynthesisQueueEvent>()
        val job = launch {
            q.enqueue(listOf(sentence(0, "a", "one two", listOf(1, 1)))).collect { events += it }
        }
        testScheduler.runCurrent()
        val chunk = events.filterIsInstance<SynthesisQueueEvent.Chunk>().single()
        assertEquals(8, chunk.item.pcm.size)
        assertEquals(0L, chunk.item.timing.words.first().startFrame)
        assertTrue(events.none { it is SynthesisQueueEvent.Ready })
        releaseSecond.complete(Unit)
        job.join()
        val ready = events.filterIsInstance<SynthesisQueueEvent.Ready>().single()
        assertEquals(13, ready.item.pcm.size)
        assertEquals(0L, ready.item.timing.words.first().startFrame)
        assertEquals(8L, ready.item.timing.words[1].startFrame)
        assertEquals("one two", ready.item.timing.text)
    }

    @Test fun cancelFromOnTheFirstChunkDoesNotRecreateTheEngineOrEmitFailed() = runTest {
        val created = AtomicInteger(0)
        val releaseSecond = CompletableDeferred<Unit>()
        val factory = {
            created.incrementAndGet()
            object : SpeechEngine {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4) { 1 }, 22_050))
                    releaseSecond.await()
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4) { 2 }, 22_050))
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        BoundedNativeDispatcher().use { dispatcher ->
            TimedSpeechEngine(factory, dispatcher, timeout = 2.seconds).use { engine ->
                val queue = LookaheadSynthesisQueue(engine)
                val events = mutableListOf<SynthesisQueueEvent>()
                val job = launch {
                    queue.enqueue(listOf(sentence(0, "a", "one two", listOf(1, 1)))).collect { ev ->
                        events += ev
                        if (ev is SynthesisQueueEvent.Chunk) queue.cancelFrom(0)
                    }
                }
                testScheduler.runCurrent()
                releaseSecond.complete(Unit)
                job.join()
                assertEquals(1, created.get(), "engine was recreated")
                assertTrue(events.any { it is SynthesisQueueEvent.Chunk }, events.toString())
                assertTrue(events.none { it is SynthesisQueueEvent.Failed }, events.toString())
            }
        }
    }

}

private fun eventIndex(event: SynthesisQueueEvent): Int = when (event) {
    is SynthesisQueueEvent.Chunk -> event.item.sentence.index
    is SynthesisQueueEvent.Ready -> event.item.sentence.index
    is SynthesisQueueEvent.Failed -> event.index
    is SynthesisQueueEvent.Spoken -> event.index
}
