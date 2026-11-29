// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Result of a call that may run uninterruptible native code on a dedicated worker.
 */
sealed interface NativeCallOutcome<out T> {
    data class Ok<T>(val value: T) : NativeCallOutcome<T>
    data class TimedOut(val timeout: Duration) : NativeCallOutcome<Nothing>
    data class Failed(val cause: Throwable) : NativeCallOutcome<Nothing>
}

/**
 * Single-thread gate for sherpa-onnx JNI (`generate` / `speak`). A hung native call cannot be
 * interrupted, so the caller waits only up to [defaultTimeout] (or a per-call override). On
 * timeout the caller is released immediately, the hung worker is abandoned (not joined), and a
 * fresh executor is installed so later sentences are not queued behind the hang.
 *
 * Pure Kotlin; unit-testable with a fake blocking [block] (see `BoundedNativeDispatcherTest`).
 * Default timeout is 15 seconds per call — long enough for a medium Piper sentence on the S22,
 * short enough to surface a wedged runtime. Jojo can change the default after the S22 bench.
 */
class BoundedNativeDispatcher(
    private val threadNamePrefix: String = "sherpa-tts-jni",
    val defaultTimeout: Duration = DEFAULT_TIMEOUT,
) : AutoCloseable {

    private val generation = AtomicInteger(0)
    private val abandonedWorkers = AtomicLong(0)
    private val lock = Any()

    @Volatile
    private var executor: ExecutorService = newExecutor()

    val abandonedWorkerCount: Long get() = abandonedWorkers.get()

    /**
     * Runs [block] on the dedicated worker. [block] may be a blocking JNI call; it must not assume
     * it can be cancelled. The caller waits on a wall-clock [java.util.concurrent.Future.get] (not
     * `withTimeout`), so a kotlinx-coroutines-test virtual clock cannot expire a still-running
     * worker, and a hung JNI call cannot stall the caller's thread either — the wait runs on
     * [Dispatchers.Default].
     */
    suspend fun <T> run(timeout: Duration = defaultTimeout, block: () -> T): NativeCallOutcome<T> {
        val (exec, submitted) = try {
            synchronized(lock) {
                val current = executor
                current to current.submit(
                    Callable {
                        try {
                            NativeCallOutcome.Ok(block())
                        } catch (t: Throwable) {
                            NativeCallOutcome.Failed(t)
                        }
                    },
                )
            }
        } catch (t: Throwable) {
            return NativeCallOutcome.Failed(t)
        }
        val nanos = timeout.inWholeNanoseconds.coerceAtLeast(0)
        return try {
            // Wall-clock wait on a pool thread, not the JNI worker and not the caller's dispatcher.
            // Future.get is the timeout, not withTimeout: a virtual test clock must not expire a
            // still-running worker, and a hung JNI call must not stall the caller's thread.
            withContext(Dispatchers.Default) {
                submitted.get(nanos, TimeUnit.NANOSECONDS)
            }
        } catch (_: TimeoutException) {
            abandonAndReplace(exec)
            NativeCallOutcome.TimedOut(timeout)
        } catch (e: ExecutionException) {
            NativeCallOutcome.Failed(e.cause ?: e)
        } catch (e: InterruptedException) {
            // A cancelled waiter must abandon the worker the same way a timeout does:
            // the JNI call cannot be interrupted, so this thread is given up.
            Thread.currentThread().interrupt()
            abandonAndReplace(exec)
            throw e
        } catch (e: CancellationException) {
            abandonAndReplace(exec)
            throw e
        }
    }

    /**
     * Abandons the current worker without joining it, and installs a new one. Safe to call from
     * any thread. No-ops if [hung] is no longer the active executor.
     */
    fun abandonAndReplace(hung: ExecutorService? = null) {
        synchronized(lock) {
            val current = executor
            if (hung != null && hung !== current) return
            abandonedWorkers.incrementAndGet()
            current.shutdownNow()
            executor = newExecutor()
        }
    }

    override fun close() {
        synchronized(lock) { executor.shutdownNow() }
    }

    private fun newExecutor(): ExecutorService {
        val gen = generation.incrementAndGet()
        val factory = ThreadFactory { r ->
            Thread(r, "$threadNamePrefix-$gen").apply { isDaemon = true }
        }
        return Executors.newSingleThreadExecutor(factory)
    }

    companion object {
        val DEFAULT_TIMEOUT: Duration = 15.seconds
    }
}
