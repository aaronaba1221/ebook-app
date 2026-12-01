// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.NativeCallOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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
 * Each [ClauseNativeRunner.call] from the inner engine is one [dispatcher] run with
 * [timeout] (default 15 s). Events already produced are forwarded as that call returns,
 * so a later clause does not hold the earlier clause's audio inside the timeout.
 * The timeout is not a single budget for every clause in the request. On timeout the
 * utterance is [SpeechEvent.Failed], the hung worker is abandoned, and [recreateInner]
 * replaces the engine. [isAvailable] is still one run with the same timeout.
 *
 * The worker Callable does not use `runBlocking`. [isAvailable] uses a same-thread
 * [Dispatchers.Unconfined] collector; the dispatcher's wall-clock
 * [java.util.concurrent.Future.get] is the timeout, not `withTimeout`.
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
        val engine = inner
        val scoped = engine as? ClauseNativeCalls
        val runner = object : ClauseNativeRunner {
            override suspend fun <T> call(block: () -> T): T {
                return when (val outcome = dispatcher.run(timeout) { block() }) {
                    is NativeCallOutcome.Ok -> outcome.value
                    is NativeCallOutcome.TimedOut -> throw NativeSynthesisException.TimedOut(timeout)
                    is NativeCallOutcome.Failed -> throw NativeSynthesisException.CallFailed(outcome.cause)
                }
            }
        }
        scoped?.bindNativeCalls(runner)
        try {
            engine.speak(request).collect { emit(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NativeSynthesisException) {
            recreateInner()
            emit(SpeechEvent.Failed(request.utteranceId, e.reason))
        } catch (t: Throwable) {
            recreateInner()
            val reason = t.message ?: t::class.simpleName ?: "native synthesis failed"
            emit(SpeechEvent.Failed(request.utteranceId, reason))
        } finally {
            scoped?.bindNativeCalls(ClauseNativeRunner.Inline)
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
     * Runs [isAvailable] on the current (JNI worker) thread without [kotlinx.coroutines.runBlocking].
     * A synchronous body completes inside [launch] before this returns; a body that suspends is
     * waited out via [CompletableFuture.get], still on the worker.
     */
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

private sealed class NativeSynthesisException(message: String, cause: Throwable?) : RuntimeException(message, cause) {
    class TimedOut(timeout: Duration) : NativeSynthesisException(
        "native synthesis timed out after $timeout",
        null,
    )

    class CallFailed(cause: Throwable) : NativeSynthesisException(
        cause.message ?: cause::class.simpleName ?: "native synthesis failed",
        cause,
    )

    val reason: String get() = message ?: "native synthesis failed"
}
