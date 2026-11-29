// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.TimedSpeechEngine
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.NativeCallOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
            object : SpeechEngine {
                override val id = "fake"
                override val displayName = "fake"
                override val isSyntheticVoice = true
                override val producesPcm = true
                override suspend fun isAvailable() = true
                override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                    emit(SpeechEvent.Started(request.utteranceId))
                    if (request.utteranceId == "hang") {
                        enteredHang.countDown()
                        releaseHung.await()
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
                assertEquals(1, events.size, "was $events")
                assertTrue(events[0] is SpeechEvent.Failed)
                assertTrue((events[0] as SpeechEvent.Failed).reason.contains("timed out"))
                assertEquals(2, created.get())

                val ok = engine.speak(SpeechRequest("ok", "two")).toList()
                assertEquals("ok", (ok.last() as SpeechEvent.Done).utteranceId)
            }
        }
        releaseHung.countDown()
    }
}
