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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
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
    /** Clause PCM for a sentence that is still synthesising. Not a new seek unit. */
    data class Chunk(val item: SynthesizedSentence) : SynthesisQueueEvent

    /** The sentence's speak() has finished. [SynthesizedSentence.pcm] is everything produced. */
    data class Ready(val item: SynthesizedSentence) : SynthesisQueueEvent
    data class Failed(val index: Int, val utteranceId: String, val reason: String) : SynthesisQueueEvent

    /**
     * A self-playing engine (system TTS) spoke or moved to a word. No PCM is attached.
     * [finished] means the utterance ended and the player may advance.
     */
    data class Spoken(
        val index: Int,
        val utteranceId: String,
        val word: app.ebook.core.model.TextRange?,
        val finished: Boolean,
    ) : SynthesisQueueEvent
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
 * A second [enqueue] collector waits until the previous one finishes or is cancelled.
 * It does not throw. Cancelling the collector releases the slot, including while the
 * job is still moving through cancellation.
 */
interface SynthesisQueue {
    val lookahead: Int
    fun enqueue(sentences: List<QueuedSentence>): Flow<SynthesisQueueEvent>
    fun cancelFrom(index: Int)
}

/**
 * In-memory look-ahead queue. Forwards each [SpeechEvent.Audio] as a
 * [SynthesisQueueEvent.Chunk] as soon as the engine emits it, then emits
 * [SynthesisQueueEvent.Ready] when that sentence's speak() completes. The chunk's
 * PCM is the sentence audio so far, and its word map is stitched onto the sentence.
 * [cancelFrom] drops later sentences. Look-ahead is still counted in sentences:
 * the in-flight slot is held until Ready or Failed, so clause audio does not
 * start an extra sentence.
 *
 * When [prefetchEnabled] is false (thermal MODERATE or hotter), nothing is synthesised
 * ahead of the sentence the collector is still holding. [notifyPrefetchChanged] wakes a
 * producer parked on the previous cap. Word timings emitted by the engine (clause audio
 * stitched back onto the sentence) are kept; otherwise timings fall back to phoneme weights.
 *
 * Prep implementation: no JNI, unit-testable on the JVM with a fake [SpeechEngine].
 */
class LookaheadSynthesisQueue(
    private val engine: SpeechEngine,
    override val lookahead: Int = 1,
    private val prefetchEnabled: () -> Boolean = { true },
    /** UI rate applied to each [SpeechRequest] when synthesis of that sentence starts. */
    private val playbackSpeed: () -> Float = { 1f },
    /**
     * For a self-playing engine, character offset into the current sentence to speak from.
     * TextToSpeech cannot resume an utterance; the remainder is a new speak().
     * PCM engines ignore this.
     */
    private val speakFromChar: (Int) -> Int = { 0 },
) : SynthesisQueue {
    init {
        require(lookahead >= 0) { "lookahead must be >= 0" }
    }

    private val cancelFromIndex = AtomicInteger(Int.MAX_VALUE)
    private val collector = Mutex()
    private val activeGate = AtomicReference<PrefetchGate?>(null)

    /** Wakes a producer waiting on the prefetch cap after a thermal change. */
    fun notifyPrefetchChanged() {
        activeGate.get()?.poke()
    }

    private fun inFlightLimit(): Int = (if (prefetchEnabled()) lookahead else 0) + 1

    override fun cancelFrom(index: Int) {
        cancelFromIndex.set(index)
    }

    override fun enqueue(sentences: List<QueuedSentence>): Flow<SynthesisQueueEvent> = flow {
        // Wait, even if the previous collector is still Cancelling. Throwing here crashed
        // the process when play, seek, skip, or a tap started the next collection early.
        collector.withLock {
        try {
            cancelFromIndex.set(Int.MAX_VALUE)
            // One slot for the item being collected, plus the current prefetch cap.
            val inFlight = PrefetchGate(::inFlightLimit)
            activeGate.set(inFlight)
            coroutineScope {
                // Buffered so a WRITE_BLOCKING drain on the playback looper cannot
                // stall the producer. The in-flight gate still caps how many
                // sentences are synthesised at once. A rendezvous channel made
                // N+1 wait until N's audio had been written.
                val out = Channel<SynthesisQueueEvent>(2)
                val producer = launch {
                    try {
                        for (sentence in sentences) {
                            if (sentence.index >= cancelFromIndex.get()) break
                            inFlight.acquire()
                            if (sentence.index >= cancelFromIndex.get()) {
                                inFlight.release()
                                break
                            }
                            when (synthesize(sentence) { event ->
                                if (sentence.index >= cancelFromIndex.get()) throw SeekCancelled()
                                out.send(event)
                            }) {
                                is SynthesizeResult.Cancelled -> {
                                    inFlight.release()
                                    break
                                }
                                is SynthesizeResult.Sent -> Unit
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
                        // Release once per sentence. A clause chunk must not free a slot
                        // or the next sentence would start before this one has finished.
                        val releaseSlot = event is SynthesisQueueEvent.Ready ||
                            event is SynthesisQueueEvent.Failed ||
                            (event is SynthesisQueueEvent.Spoken && event.finished)
                        if (releaseSlot) inFlight.release()
                    }
                } finally {
                    producer.cancel()
                }
            }
        } finally {
            activeGate.set(null)
        }
        }
    }

    private suspend fun synthesize(
        sentence: QueuedSentence,
        emit: suspend (SynthesisQueueEvent) -> Unit,
    ): SynthesizeResult {
        val speed = playbackSpeed()
        val request = if (speed == sentence.request.speed) sentence.request else sentence.request.copy(speed = speed)
        if (!engine.producesPcm) return synthesizeSelf(sentence, request, emit)
        val from = wordCut(request.text, speakFromChar(sentence.index))
        val spoken = if (from == 0) request else request.copy(text = request.text.substring(from))
        return try {
            val pcm = ShortArrayBuffer()
            var sampleRate = 0
            var failureReason: String? = null
            val wordRanges = ArrayList<SpeechEvent.WordRange>()
            var sentenceBase = 0L
            var lastRelative = Long.MIN_VALUE
            engine.speak(spoken).collect { event ->
                if (sentence.index >= cancelFromIndex.get()) throw SeekCancelled()
                when (event) {
                    is SpeechEvent.Audio -> {
                        sampleRate = event.sampleRateHz
                        pcm.append(event.samples)
                        emit(
                            SynthesisQueueEvent.Chunk(
                                sentenceSnapshot(sentence, pcm, sampleRate, wordRanges, complete = false, cut = from),
                            ),
                        )
                    }
                    is SpeechEvent.Failed -> failureReason = event.reason
                    is SpeechEvent.WordRange -> {
                        val relative = event.atFrame ?: 0L
                        // A new sentence restarts clause frames at 0. One-word sentences
                        // restart at the same 0 the previous sentence used, so a repeated
                        // 0 after PCM already exists is also a new sentence. Later clauses
                        // of the same sentence start above 0 and are left alone.
                        val newSentence = lastRelative != Long.MIN_VALUE &&
                            (relative < lastRelative || (relative == 0L && pcm.size > 0))
                        if (newSentence) sentenceBase = pcm.size.toLong()
                        lastRelative = relative
                        wordRanges.add(event.copy(atFrame = sentenceBase + relative))
                    }
                    is SpeechEvent.Started, is SpeechEvent.Done -> Unit
                }
            }
            val reason = failureReason
            if (reason != null) {
                emit(SynthesisQueueEvent.Failed(sentence.index, sentence.request.utteranceId, reason))
                return SynthesizeResult.Sent
            }
            emit(
                SynthesisQueueEvent.Ready(
                    sentenceSnapshot(sentence, pcm, sampleRate, wordRanges, complete = true, cut = from),
                ),
            )
            SynthesizeResult.Sent
        } catch (_: SeekCancelled) {
            SynthesizeResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(
                SynthesisQueueEvent.Failed(
                    sentence.index,
                    sentence.request.utteranceId,
                    e.message ?: e::class.simpleName ?: "synthesis failed",
                ),
            )
            SynthesizeResult.Sent
        }
    }

    /** System TTS plays itself. Do not invent an empty PCM buffer for the AudioTrack. */
    private suspend fun synthesizeSelf(
        sentence: QueuedSentence,
        request: SpeechRequest,
        emit: suspend (SynthesisQueueEvent) -> Unit,
    ): SynthesizeResult {
        val from = wordCut(request.text, speakFromChar(sentence.index))
        if (from >= request.text.length && request.text.isNotEmpty()) {
            emit(SynthesisQueueEvent.Spoken(sentence.index, request.utteranceId, word = null, finished = true))
            return SynthesizeResult.Sent
        }
        val spoken = if (from == 0) request else request.copy(text = request.text.substring(from))
        return try {
            engine.speak(spoken).collect { event ->
                if (sentence.index >= cancelFromIndex.get()) throw SeekCancelled()
                when (event) {
                    is SpeechEvent.WordRange -> {
                        val start = (event.range.start + from).coerceAtMost(request.text.length)
                        val end = (event.range.end + from).coerceAtMost(request.text.length)
                        if (end >= start) {
                            emit(
                                SynthesisQueueEvent.Spoken(
                                    sentence.index,
                                    request.utteranceId,
                                    TextRange(start, end),
                                    finished = false,
                                ),
                            )
                        }
                    }
                    is SpeechEvent.Done -> emit(
                        SynthesisQueueEvent.Spoken(sentence.index, request.utteranceId, word = null, finished = true),
                    )
                    is SpeechEvent.Failed -> {
                        emit(SynthesisQueueEvent.Failed(sentence.index, request.utteranceId, event.reason))
                        return@collect
                    }
                    is SpeechEvent.Audio, is SpeechEvent.Started -> Unit
                }
            }
            SynthesizeResult.Sent
        } catch (_: SeekCancelled) {
            SynthesizeResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(
                SynthesisQueueEvent.Failed(
                    sentence.index,
                    request.utteranceId,
                    e.message ?: e::class.simpleName ?: "synthesis failed",
                ),
            )
            SynthesizeResult.Sent
        }
    }

    private fun sentenceSnapshot(
        sentence: QueuedSentence,
        pcm: ShortArrayBuffer,
        sampleRate: Int,
        wordRanges: List<SpeechEvent.WordRange>,
        complete: Boolean,
        cut: Int = 0,
    ): SynthesizedSentence {
        val frames = pcm.size.toLong()
        val spoken = if (cut <= 0) sentence else sentence.copy(
            request = sentence.request.copy(text = sentence.request.text.substring(cut.coerceAtMost(sentence.request.text.length))),
        )
        val compressed = WordTimingEstimator.rangesAreCompressed(wordRanges.size, frames, sampleRate)
        val built = if (wordRanges.isNotEmpty() && wordRanges.all { it.atFrame != null } && !compressed) {
            timingFromWordRanges(spoken, sampleRate, frames, wordRanges)
        } else {
            // A prefix of the sentence must not own every word. That runs the
            // highlight several lines ahead of the voice within the first second.
            estimatedTiming(spoken, sampleRate, frames, allowMismatch = !complete || compressed)
        }
        val timing = shiftTiming(built, cut, sentence.request.text)
        return SynthesizedSentence(
            sentence = sentence,
            pcm = pcm.toShortArray(),
            sampleRateHz = sampleRate,
            timing = timing,
        )
    }
}

private fun wordCut(text: String, offset: Int): Int {
    if (text.isEmpty() || offset <= 0) return 0
    val at = offset.coerceAtMost(text.length)
    if (at >= text.length) return 0
    return WordTimingEstimator.wordStartAt(text, at)
}

private fun shiftTiming(
    map: WordTimingEstimator.TimingMap,
    cut: Int,
    fullText: String,
): WordTimingEstimator.TimingMap {
    if (cut <= 0) return map
    return map.copy(
        text = fullText,
        words = map.words.map { word ->
            word.copy(range = TextRange(word.range.start + cut, word.range.end + cut))
        },
    )
}

private fun estimatedTiming(
    sentence: QueuedSentence,
    sampleRate: Int,
    frames: Long,
    allowMismatch: Boolean,
): WordTimingEstimator.TimingMap {
    val text = sentence.request.text
    val words = WordTimingEstimator.words(text)
    val counts = when {
        sentence.phonemeCounts.size == words.size -> sentence.phonemeCounts
        sentence.phonemeCounts.isEmpty() || allowMismatch -> words.map { it.length + 1 }
        else -> sentence.phonemeCounts
    }
    val timeline = if (allowMismatch) {
        WordTimingEstimator.timelineForPrefix(sampleRate, text, frames)
    } else {
        frames
    }
    return if (words.isEmpty() || timeline <= 0) {
        WordTimingEstimator.TimingMap(
            utteranceId = sentence.request.utteranceId,
            text = text,
            sampleRateHz = sampleRate,
            totalFrames = frames,
            words = emptyList(),
        )
    } else {
        WordTimingEstimator.timingMap(
            utteranceId = sentence.request.utteranceId,
            text = text,
            sampleRateHz = sampleRate,
            totalFrames = timeline,
            phonemeCounts = counts,
        )
    }
}

private fun timingFromWordRanges(
    sentence: QueuedSentence,
    sampleRateHz: Int,
    frames: Long,
    wordRanges: List<SpeechEvent.WordRange>,
): WordTimingEstimator.TimingMap {
    val words = wordRanges.mapIndexed { i, event ->
        val start = event.atFrame ?: 0L
        val next = wordRanges.getOrNull(i + 1)?.atFrame
        val end = if (i == wordRanges.lastIndex) frames else (next ?: frames)
        WordTimingEstimator.TimedWord(
            range = event.range,
            startFrame = start.coerceAtLeast(0L),
            endFrame = end.coerceAtLeast(start),
            phonemeCount = 1,
        )
    }
    return WordTimingEstimator.TimingMap(
        utteranceId = sentence.request.utteranceId,
        text = sentence.request.text,
        sampleRateHz = sampleRateHz,
        totalFrames = frames,
        words = words,
    )
}

/**
 * In-flight cap that re-reads its limit. Thermal prefetch changes call [poke]
 * so a producer parked on the old cap does not wait for the next release.
 */
private class PrefetchGate(private val limit: () -> Int) {
    private val lock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var held = 0

    suspend fun acquire() {
        while (true) {
            val acquired = lock.withLock {
                if (held < limit()) {
                    held++
                    true
                } else {
                    false
                }
            }
            if (acquired) return
            wake.receive()
        }
    }

    suspend fun release() {
        lock.withLock {
            if (held > 0) held--
        }
        wake.trySend(Unit)
    }

    fun poke() {
        wake.trySend(Unit)
    }
}

private fun eventIndex(event: SynthesisQueueEvent): Int = when (event) {
    is SynthesisQueueEvent.Chunk -> event.item.sentence.index
    is SynthesisQueueEvent.Ready -> event.item.sentence.index
    is SynthesisQueueEvent.Failed -> event.index
    is SynthesisQueueEvent.Spoken -> event.index
}

private sealed interface SynthesizeResult {
    data object Cancelled : SynthesizeResult
    data object Sent : SynthesizeResult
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
