// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.TextRange
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/** One sentence accepted by the look-ahead synthesis queue. */
data class QueuedSentence(
    val index: Int,
    val request: SpeechRequest,
    val sourceRange: TextRange,
    val phonemeCounts: List<Int> = emptyList(),
)

data class SynthesizedSentence(
    val sentence: QueuedSentence,
    val pcm: ShortArray,
    val sampleRateHz: Int,
    val timing: WordTimingEstimator.TimingMap,
)

sealed interface SynthesisQueueEvent {
    data class Ready(val item: SynthesizedSentence) : SynthesisQueueEvent
    data class Failed(val index: Int, val utteranceId: String, val reason: String) : SynthesisQueueEvent
}

/**
 * Producer/consumer queue: synthesise sentence N+1 while N plays.
 *
 * [lookahead] is the number of sentences that may be synthesised *ahead* of the one the
 * collector currently holds (1 = classic N+1). The cap is enforced here so an eager collector
 * (or `toList()`) cannot synthesise a whole chapter into memory. The full player starts
 * playback of item i as soon as it is [SynthesisQueueEvent.Ready]; this class only does
 * synthesis.
 *
 * Implementations must be cancellable (seek / skip / stop). The real sherpa-onnx wrapper will
 * confine JNI to a bounded dispatcher (DESIGN.md § threading). [cancelFrom] is cooperative:
 * it is checked between sentences and between engine events; a hang inside the engine with no
 * emissions is not interrupted until the engine itself is cancelled with the collector.
 *
 * A second concurrent [enqueue] collector fails fast with [IllegalStateException]. A new
 * collection may start after the previous one completes or is cancelled.
 */
interface SynthesisQueue {
    val lookahead: Int
    fun enqueue(sentences: List<QueuedSentence>): Flow<SynthesisQueueEvent>
    fun cancelFrom(index: Int)
}

/**
 * In-memory look-ahead queue. Collects each engine [SpeechEngine.speak] flow to completion
 * (or failure), builds a [WordTimingEstimator] map, and emits [SynthesisQueueEvent.Ready] in
 * sentence order. [cancelFrom] drops later sentences.
 *
 * Prep implementation: no JNI, unit-testable on the JVM with a fake [SpeechEngine].
 */
class LookaheadSynthesisQueue(
    private val engine: SpeechEngine,
    override val lookahead: Int = 1,
) : SynthesisQueue {
    init {
        require(lookahead >= 0) { "lookahead must be >= 0" }
    }

    private val cancelFromIndex = AtomicInteger(Int.MAX_VALUE)
    private val collecting = AtomicBoolean(false)

    override fun cancelFrom(index: Int) {
        cancelFromIndex.set(index)
    }

    override fun enqueue(sentences: List<QueuedSentence>): Flow<SynthesisQueueEvent> = flow {
        check(collecting.compareAndSet(false, true)) {
            "LookaheadSynthesisQueue already has a collector; only one enqueue() collection is allowed at a time"
        }
        try {
            cancelFromIndex.set(Int.MAX_VALUE)
            // One slot for the item being collected, plus [lookahead] prepared ahead of it.
            val inFlight = Semaphore(lookahead + 1)
            coroutineScope {
                val out = Channel<SynthesisQueueEvent>(Channel.RENDEZVOUS)
                val producer = launch {
                    try {
                        for (sentence in sentences) {
                            if (sentence.index >= cancelFromIndex.get()) break
                            inFlight.acquire()
                            if (sentence.index >= cancelFromIndex.get()) {
                                inFlight.release()
                                break
                            }
                            when (val result = synthesize(sentence)) {
                                is SynthesizeResult.Cancelled -> {
                                    inFlight.release()
                                    break
                                }
                                is SynthesizeResult.Event -> {
                                    if (sentence.index >= cancelFromIndex.get()) {
                                        inFlight.release()
                                        break
                                    }
                                    out.send(result.event)
                                }
                            }
                        }
                    } finally {
                        out.close()
                    }
                }
                try {
                    for (event in out) {
                        // Check after the previous emit, so cancelFrom() in the collector
                        // drops already-prefetched work instead of delivering it.
                        if (eventIndex(event) >= cancelFromIndex.get()) break
                        emit(event)
                        inFlight.release()
                    }
                } finally {
                    producer.cancel()
                }
            }
        } finally {
            collecting.set(false)
        }
    }

    private suspend fun synthesize(sentence: QueuedSentence): SynthesizeResult {
        return try {
            val pcm = ShortArrayBuffer()
            var sampleRate = 0
            var failureReason: String? = null
            engine.speak(sentence.request).collect { event ->
                if (sentence.index >= cancelFromIndex.get()) throw SeekCancelled()
                when (event) {
                    is SpeechEvent.Audio -> {
                        sampleRate = event.sampleRateHz
                        pcm.append(event.samples)
                    }
                    is SpeechEvent.Failed -> failureReason = event.reason
                    is SpeechEvent.Started, is SpeechEvent.WordRange, is SpeechEvent.Done -> Unit
                }
            }
            val reason = failureReason
            if (reason != null) {
                return SynthesizeResult.Event(
                    SynthesisQueueEvent.Failed(sentence.index, sentence.request.utteranceId, reason),
                )
            }
            val frames = pcm.size.toLong() // mono 16-bit: one sample = one frame
            val phonemeCounts = sentence.phonemeCounts.ifEmpty {
                WordTimingEstimator.words(sentence.request.text).map { it.length + 1 }
            }
            val timing = WordTimingEstimator.timingMap(
                utteranceId = sentence.request.utteranceId,
                text = sentence.request.text,
                sampleRateHz = sampleRate,
                totalFrames = frames,
                phonemeCounts = phonemeCounts,
            )
            SynthesizeResult.Event(
                SynthesisQueueEvent.Ready(
                    SynthesizedSentence(
                        sentence = sentence,
                        pcm = pcm.toShortArray(),
                        sampleRateHz = sampleRate,
                        timing = timing,
                    ),
                ),
            )
        } catch (_: SeekCancelled) {
            SynthesizeResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SynthesizeResult.Event(
                SynthesisQueueEvent.Failed(
                    sentence.index,
                    sentence.request.utteranceId,
                    e.message ?: e::class.simpleName ?: "synthesis failed",
                ),
            )
        }
    }
}

private fun eventIndex(event: SynthesisQueueEvent): Int = when (event) {
    is SynthesisQueueEvent.Ready -> event.item.sentence.index
    is SynthesisQueueEvent.Failed -> event.index
}

private sealed interface SynthesizeResult {
    data object Cancelled : SynthesizeResult
    data class Event(val event: SynthesisQueueEvent) : SynthesizeResult
}

/** Growable mono PCM buffer; avoids boxing each sample in [ArrayList]. */
private class ShortArrayBuffer {
    private var data = ShortArray(0)
    var size: Int = 0
        private set

    fun append(samples: ShortArray) {
        val need = size + samples.size
        if (need > data.size) {
            data = data.copyOf(max(need, max(16, data.size * 2)))
        }
        samples.copyInto(data, size)
        size = need
    }

    fun toShortArray(): ShortArray = if (size == data.size) data else data.copyOf(size)
}

private class SeekCancelled : RuntimeException()
