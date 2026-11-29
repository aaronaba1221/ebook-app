// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.NativeCallOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import kotlin.time.Duration

/**
 * Wraps a [SpeechEngine] whose `speak()` / `isAvailable()` may call uninterruptible JNI. Each
 * call is submitted to [dispatcher]'s single worker with [timeout]. On timeout or a worker
 * failure the sentence is emitted as [SpeechEvent.Failed] (or [isAvailable] returns false), the
 * inner engine is dropped (close is not awaited — it may also hang), and [factory] builds a
 * replacement so the next utterance does not share possibly-corrupt native state.
 *
 * [factory] must return a new engine instance each time; it is called on the caller's thread.
 *
 * The worker Callable is a blocking collect (no `runBlocking` on the JNI thread). A
 * same-thread [Dispatchers.Unconfined] collector is used so a synchronous `speak()` Flow
 * runs on the worker; the dispatcher's wall-clock [java.util.concurrent.Future.get] is still
 * the timeout.
 *
 * If this instance [ownsDispatcher] (the no-dispatcher constructor), [close] shuts that
 * dispatcher down. An injected dispatcher is left open for the caller to close.
 */
class TimedSpeechEngine private constructor(
    private val factory: () -> SpeechEngine,
    private val dispatcher: BoundedNativeDispatcher,
    val ownsDispatcher: Boolean,
    private val timeout: Duration,
) : SpeechEngine {

    constructor(
        factory: () -> SpeechEngine,
        timeout: Duration = BoundedNativeDispatcher.DEFAULT_TIMEOUT,
    ) : this(factory, BoundedNativeDispatcher(), ownsDispatcher = true, timeout)

    constructor(
        factory: () -> SpeechEngine,
        dispatcher: BoundedNativeDispatcher,
        timeout: Duration = dispatcher.defaultTimeout,
    ) : this(factory, dispatcher, ownsDispatcher = false, timeout)

    @Volatile
    private var inner: SpeechEngine = factory()

    override val id: String get() = inner.id
    override val displayName: String get() = inner.displayName
    override val isSyntheticVoice: Boolean get() = inner.isSyntheticVoice
    override val producesPcm: Boolean get() = inner.producesPcm

    override suspend fun isAvailable(): Boolean {
        return when (val outcome = dispatcher.run(timeout) { availableOnWorker() }) {
            is NativeCallOutcome.Ok -> outcome.value
            is NativeCallOutcome.TimedOut -> {
                recreateInner()
                false
            }
            is NativeCallOutcome.Failed -> {
                recreateInner()
                false
            }
        }
    }

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        val outcome = dispatcher.run(timeout) { speakOnWorker(request) }
        when (outcome) {
            is NativeCallOutcome.Ok -> {
                for (event in outcome.value) emit(event)
            }
            is NativeCallOutcome.TimedOut -> {
                recreateInner()
                emit(
                    SpeechEvent.Failed(
                        request.utteranceId,
                        "native synthesis timed out after $timeout",
                    ),
                )
            }
            is NativeCallOutcome.Failed -> {
                recreateInner()
                val reason = outcome.cause.message ?: outcome.cause::class.simpleName ?: "native synthesis failed"
                emit(SpeechEvent.Failed(request.utteranceId, reason))
            }
        }
    }

    /**
     * Installs a fresh inner engine without waiting for the previous one to close. The old
     * instance is closed in the background only if [close] returns promptly; a hung close is
     * abandoned with the old worker.
     */
    @Synchronized
    fun recreateInner() {
        val old = inner
        inner = factory()
        // The dispatcher already abandons a hung worker on timeout. Do not replace the
        // fresh executor here — that would drop the thread the next utterance needs.
        Thread({
            try {
                old.close()
            } catch (_: Throwable) {
                // Abandoned; do not surface to the caller.
            }
        }, "sherpa-tts-abandon-close").apply { isDaemon = true }.start()
    }

    override fun close() {
        try {
            inner.close()
        } catch (_: Throwable) {
            // Best-effort.
        }
        if (ownsDispatcher) {
            dispatcher.close()
        }
    }

    /**
     * Collect [SpeechEngine.speak] on the current (JNI worker) thread without [kotlinx.coroutines.runBlocking].
     * A synchronous Flow completes inside [launch] before this returns; a Flow that suspends is
     * waited out via [CompletableFuture.get], still on the worker, until the dispatcher times out.
     */
    private fun speakOnWorker(request: SpeechRequest): List<SpeechEvent> {
        return awaitOnWorker { inner.speak(request).toList() }
    }

    private fun availableOnWorker(): Boolean {
        return awaitOnWorker { inner.isAvailable() }
    }

    private fun <T> awaitOnWorker(block: suspend () -> T): T {
        val future = CompletableFuture<T>()
        CoroutineScope(Dispatchers.Unconfined).launch {
            try {
                future.complete(block())
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return try {
            future.get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }
    }
}
