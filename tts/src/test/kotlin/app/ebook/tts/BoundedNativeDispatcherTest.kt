// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.ClauseNativeCalls
import app.ebook.tts.engines.ClauseNativeRunner
import app.ebook.tts.engines.TimedSpeechEngine
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.NativeCallOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertFalse
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class BoundedNativeDispatcherTest {

    @Test fun successfulCallReturnsValue() = runBlocking {
        BoundedNativeDispatcher().use { dispatcher ->
            val outcome = dispatcher.run(200.milliseconds) { "ok" }
            assertTrue(outcome is NativeCallOutcome.Ok, "was $outcome")
            assertEquals("ok", (outcome as NativeCallOutcome.Ok).value)
        }
    }

    @Test fun timeoutAbandonsWorkerAndLetsTheNextCallProceed() = runBlocking {
        BoundedNativeDispatcher().use { dispatcher ->
            val started = CountDownLatch(1)
            val releaseHung = CountDownLatch(1)
            val first = async(Dispatchers.Default) {
                dispatcher.run(80.milliseconds) {
                    started.countDown()
                    releaseHung.await()
                    "never"
                }
            }
            assertTrue(started.await(1, TimeUnit.SECONDS))
            val timedOut = first.await()
            assertTrue(timedOut is NativeCallOutcome.TimedOut, "was $timedOut")
            assertEquals(1, dispatcher.abandonedWorkerCount)

            val second = dispatcher.run(200.milliseconds) { "next" }
            assertTrue(second is NativeCallOutcome.Ok, "was $second")
            assertEquals("next", (second as NativeCallOutcome.Ok).value)
            releaseHung.countDown()
        }
    }

    @Test fun blockExceptionIsFailedNotTimeout() = runBlocking {
        BoundedNativeDispatcher().use { dispatcher ->
            val outcome = dispatcher.run(200.milliseconds) { error("boom") }
            assertTrue(outcome is NativeCallOutcome.Failed, "was $outcome")
            assertEquals("boom", (outcome as NativeCallOutcome.Failed).cause.message)
        }
    }

    @Test fun timedSpeechEngineEmitsFailedAndRecreatesOnTimeout() = runBlocking {
        val created = AtomicInteger(0)
        val enteredHang = CountDownLatch(1)
        val releaseHung = CountDownLatch(1)
        val factory = {
            created.incrementAndGet()
            object : SpeechEngine, ClauseNativeCalls {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                private var runner: ClauseNativeRunner = ClauseNativeRunner.Inline
                override fun bindNativeCalls(runner: ClauseNativeRunner) { this.runner = runner }
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    emit(SpeechEvent.Started(request.utteranceId))
                    if (request.utteranceId == "hang") {
                        runner.call {
                            enteredHang.countDown()
                            releaseHung.await()
                        }
                    }
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(2), 22_050))
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        BoundedNativeDispatcher().use { dispatcher ->
            TimedSpeechEngine(factory, dispatcher, timeout = 80.milliseconds).use { engine ->
                assertEquals(1, created.get())
                val hung = async(Dispatchers.Default) { engine.speak(SpeechRequest("hang", "one")).toList() }
                assertTrue(enteredHang.await(1, TimeUnit.SECONDS))
                val events = hung.await()
                assertTrue(events.last() is SpeechEvent.Failed, "was $events")
                assertTrue(events.none { it is SpeechEvent.Audio }, "was $events")
                assertTrue((events.last() as SpeechEvent.Failed).reason.contains("timed out"))
                assertEquals(2, created.get())

                val ok = engine.speak(SpeechRequest("ok", "two")).toList()
                assertEquals("ok", (ok.last() as SpeechEvent.Done).utteranceId)
            }
        }
        releaseHung.countDown()
    }

    @Test fun secondClauseTimeoutStillDeliversTheFirstClause() = runBlocking {
        val created = AtomicInteger(0)
        val enteredHang = CountDownLatch(1)
        val releaseHung = CountDownLatch(1)
        val factory = {
            created.incrementAndGet()
            object : SpeechEngine, ClauseNativeCalls {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                private var runner: ClauseNativeRunner = ClauseNativeRunner.Inline
                override fun bindNativeCalls(runner: ClauseNativeRunner) { this.runner = runner }
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    val first = runner.call { ShortArray(4) { 1 } }
                    emit(SpeechEvent.Audio(request.utteranceId, first, 22_050))
                    if (request.utteranceId == "hang") {
                        runner.call {
                            enteredHang.countDown()
                            releaseHung.await()
                            ShortArray(4)
                        }
                    }
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4) { 2 }, 22_050))
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        BoundedNativeDispatcher().use { dispatcher ->
            TimedSpeechEngine(factory, dispatcher, timeout = 80.milliseconds).use { engine ->
                val events = engine.speak(SpeechRequest("hang", "one")).toList()
                assertEquals(1, events.count { it is SpeechEvent.Audio }, "was $events")
                assertEquals(4, (events.filterIsInstance<SpeechEvent.Audio>().single()).samples.size)
                assertTrue(events.last() is SpeechEvent.Failed, "was $events")
                assertTrue((events.last() as SpeechEvent.Failed).reason.contains("timed out"))
                assertEquals(2, created.get())
                val ok = engine.speak(SpeechRequest("ok", "two")).toList()
                assertTrue(ok.last() is SpeechEvent.Done, "was $ok")
            }
        }
        releaseHung.countDown()
        assertTrue(enteredHang.await(1, TimeUnit.SECONDS))
    }

    @Test fun eachGenerateHasItsOwnTimeout() = runBlocking {
        val factory = {
            object : SpeechEngine, ClauseNativeCalls {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                private var runner: ClauseNativeRunner = ClauseNativeRunner.Inline
                override fun bindNativeCalls(runner: ClauseNativeRunner) { this.runner = runner }
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    repeat(5) {
                        runner.call { Thread.sleep(40) }
                        emit(SpeechEvent.Audio(request.utteranceId, ShortArray(1), 22_050))
                    }
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        BoundedNativeDispatcher().use { dispatcher ->
            // Five 40 ms calls sum past 150 ms. One shared budget would fail the utterance.
            TimedSpeechEngine(factory, dispatcher, timeout = 150.milliseconds).use { engine ->
                val events = engine.speak(SpeechRequest("paced", "one")).toList()
                assertEquals(5, events.count { it is SpeechEvent.Audio }, "was $events")
                assertTrue(events.last() is SpeechEvent.Done, "was $events")
            }
        }
    }

    @Test fun cancelledWaiterAbandonsWorkerTheSameAsATimeout() = runBlocking {
        BoundedNativeDispatcher().use { dispatcher ->
            val started = CountDownLatch(1)
            val releaseHung = CountDownLatch(1)
            val job = launch(Dispatchers.Default) {
                dispatcher.run(5_000.milliseconds) {
                    started.countDown()
                    releaseHung.await()
                    "never"
                }
            }
            assertTrue(started.await(1, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertEquals(1, dispatcher.abandonedWorkerCount)

            val second = dispatcher.run(200.milliseconds) { "next" }
            assertTrue(second is NativeCallOutcome.Ok, "was $second")
            assertEquals("next", (second as NativeCallOutcome.Ok).value)
            releaseHung.countDown()
        }
    }

    @Test fun closeDoesNotCloseAnInjectedDispatcher() = runBlocking {
        BoundedNativeDispatcher().use { dispatcher ->
            val factory = {
                object : SpeechEngine {
                    override val id = "fake"
                    override val displayName = "fake"
                    override val isSyntheticVoice = true
                    override val producesPcm = true
                    override suspend fun isAvailable() = true
                    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                        emit(SpeechEvent.Done(request.utteranceId))
                    }
                    override fun close() = Unit
                }
            }
            val engine = TimedSpeechEngine(factory, dispatcher, timeout = 200.milliseconds)
            assertFalse(engine.ownsDispatcher)
            engine.close()
            val outcome = dispatcher.run(200.milliseconds) { "still-open" }
            assertTrue(outcome is NativeCallOutcome.Ok, "was $outcome")
            assertEquals("still-open", (outcome as NativeCallOutcome.Ok).value)
        }
    }

    @Test fun closeShutsDownAnOwnedDispatcher() = runBlocking {
        val factory = {
            object : SpeechEngine, ClauseNativeCalls {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                private var runner: ClauseNativeRunner = ClauseNativeRunner.Inline
                override fun bindNativeCalls(runner: ClauseNativeRunner) { this.runner = runner }
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    runner.call { Unit }
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        val engine = TimedSpeechEngine(factory, timeout = 200.milliseconds)
        assertTrue(engine.ownsDispatcher)
        engine.close()
        val events = engine.speak(SpeechRequest("after-close", "x")).toList()
        assertEquals(1, events.size)
        assertTrue(events[0] is SpeechEvent.Failed, "was $events")
    }

    @Test fun isAvailableIsBoundByTimeoutAndReturnsFalse() = runBlocking {
        val entered = CountDownLatch(1)
        val releaseHung = CountDownLatch(1)
        val created = AtomicInteger(0)
        val factory = {
            created.incrementAndGet()
            object : SpeechEngine {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                override suspend fun isAvailable(): Boolean {
                    entered.countDown()
                    releaseHung.await()
                    return true
                }
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    emit(SpeechEvent.Done(request.utteranceId))
                }
                override fun close() = Unit
            }
        }
        BoundedNativeDispatcher().use { dispatcher ->
            TimedSpeechEngine(factory, dispatcher, timeout = 80.milliseconds).use { engine ->
                val firstCreated = created.get()
                val available = engine.isAvailable()
                assertFalse(available)
                assertTrue(entered.await(1, TimeUnit.SECONDS))
                assertNotEquals(firstCreated, created.get(), "hung isAvailable should recreate the inner engine")
            }
        }
        releaseHung.countDown()
    }

}
