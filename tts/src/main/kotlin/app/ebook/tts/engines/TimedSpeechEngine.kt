// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.BoundedNativeDispatcher
import app.ebook.tts.playback.NativeCallOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration

/**
 * Wraps a [SpeechEngine] whose `speak()` may call uninterruptible JNI. Each utterance is collected
 * on [dispatcher]'s single worker, with [timeout]. On timeout or a worker failure the sentence is
 * emitted as [SpeechEvent.Failed], the inner engine is dropped (close is not awaited — it may also
 * hang), and [factory] builds a replacement so the next utterance does not share possibly-corrupt
 * native state.
 *
 * [factory] must return a new engine instance each time; it is called on the caller's thread.
 */
class TimedSpeechEngine(
    private val factory: () -> SpeechEngine,
    private val dispatcher: BoundedNativeDispatcher,
    private val timeout: Duration = dispatcher.defaultTimeout,
) : SpeechEngine {

    @Volatile
    private var inner: SpeechEngine = factory()

    override val id: String get() = inner.id
    override val displayName: String get() = inner.displayName
    override val isSyntheticVoice: Boolean get() = inner.isSyntheticVoice
    override val producesPcm: Boolean get() = inner.producesPcm

    override suspend fun isAvailable(): Boolean = inner.isAvailable()

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        val outcome = dispatcher.run(timeout) {
            // Collect on the worker thread. speak() itself may block in JNI and cannot be cancelled.
            runBlocking { inner.speak(request).toList() }
        }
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
        dispatcher.close()
        try {
            inner.close()
        } catch (_: Throwable) {
            // Best-effort.
        }
    }
}
