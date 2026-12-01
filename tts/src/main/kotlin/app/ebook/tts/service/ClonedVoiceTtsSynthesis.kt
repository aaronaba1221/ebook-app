// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import app.ebook.core.model.TextRange
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Streams one [SpeechEngine.speak] into a [SynthesisCallback] on the calling
 * thread, which for [ClonedVoiceTtsService] is the framework synthesis thread.
 *
 * [SynthesisCallback.start] runs on the first audio. Each later clause is
 * [SynthesisCallback.audioAvailable] as that clause's PCM arrives. [rangeStart]
 * markers use the same frame cursor as [ClonedVoiceTtsPcm]. [SynthesisCallback.done]
 * runs after [SpeechEvent.Done]. A failure or an exception calls
 * [SynthesisCallback.error] and then [done], including when some audio already
 * went out. Stop calls [done] only after [SynthesisCallback.start], and does
 * not call [SynthesisCallback.error]. The callback is not retained after this
 * function returns.
 */
object ClonedVoiceTtsSynthesis {
    fun speak(
        engine: SpeechEngine,
        request: SpeechRequest,
        callback: SynthesisCallback,
        shouldStop: () -> Boolean,
    ) {
        val stream = ClonedVoiceTtsStream(callback, shouldStop)
        try {
            runBlocking {
                try {
                    engine.speak(request).collect { event ->
                        if (stream.isFinished) return@collect
                        if (shouldStop()) throw SynthesisStopped()
                        when (event) {
                            is SpeechEvent.Started -> Unit
                            is SpeechEvent.WordRange -> stream.addWord(event.range, event.atFrame ?: 0L)
                            is SpeechEvent.Audio -> {
                                if (!stream.ensureStarted(event.sampleRateHz)) throw SynthesisStopped()
                                if (!stream.write(event.samples)) throw SynthesisStopped()
                            }
                            is SpeechEvent.Failed -> {
                                stream.fail(TextToSpeech.ERROR_SYNTHESIS)
                                throw SynthesisStopped()
                            }
                            is SpeechEvent.Done -> {
                                stream.finish()
                                throw SynthesisStopped()
                            }
                        }
                    }
                } catch (_: SynthesisStopped) {
                    if (!stream.isFinished) stream.stop()
                } catch (_: CancellationException) {
                    if (!stream.isFinished) stream.stop()
                }
            }
        } catch (_: Throwable) {
            stream.fail(TextToSpeech.ERROR_SYNTHESIS)
        }
        if (!stream.isFinished) stream.fail(TextToSpeech.ERROR_SYNTHESIS)
    }
}

/** Leaves the speak() collector without a non-local return across try/catch. */
private class SynthesisStopped : CancellationException("synthesis finished or stopped")

/**
 * Incremental [SynthesisCallback] writer. Word frames that restart (a new
 * sentence inside the request) are placed after the samples already written,
 * so [SynthesisCallback.rangeStart] stays aligned with the bytes pushed so far.
 */
internal class ClonedVoiceTtsStream(
    private val callback: SynthesisCallback,
    private val shouldStop: () -> Boolean,
) {
    private var started = false
    private var finished = false
    private val words = ArrayList<WordTimingEstimator.TimedWord>()
    private var wordIndex = 0
    private var writtenFrames = 0L
    private var sentenceOrigin = 0L
    private var lastRelative = Long.MIN_VALUE

    val isFinished: Boolean get() = finished

    fun addWord(range: TextRange, relativeFrame: Long) {
        if (finished) return
        val newSentence = lastRelative != Long.MIN_VALUE &&
            (relativeFrame < lastRelative || (relativeFrame == 0L && writtenFrames > 0L))
        if (newSentence) sentenceOrigin = writtenFrames
        lastRelative = relativeFrame
        val frame = sentenceOrigin + relativeFrame
        words += WordTimingEstimator.TimedWord(
            range = range,
            startFrame = frame,
            endFrame = frame,
            phonemeCount = 1,
        )
    }

    fun ensureStarted(sampleRateHz: Int): Boolean {
        if (finished) return false
        if (started) return true
        if (shouldStop()) {
            stop()
            return false
        }
        val start = try {
            callback.start(sampleRateHz, AudioFormat.ENCODING_PCM_16BIT, ClonedVoiceTtsPcm.CHANNELS)
        } catch (_: Throwable) {
            fail(TextToSpeech.ERROR_OUTPUT)
            return false
        }
        if (start != TextToSpeech.SUCCESS) {
            fail(TextToSpeech.ERROR_OUTPUT)
            return false
        }
        started = true
        return true
    }

    fun write(samples: ShortArray): Boolean {
        if (finished || !started) return false
        val maxBytes = try {
            callback.maxBufferSize
        } catch (_: Throwable) {
            8192
        }.coerceAtLeast(ClonedVoiceTtsPcm.BYTES_PER_SAMPLE)
        val maxSamples = (maxBytes / ClonedVoiceTtsPcm.BYTES_PER_SAMPLE).coerceAtLeast(1)
        var index = 0
        try {
            while (index < samples.size) {
                if (shouldStop()) {
                    stop()
                    return false
                }
                val absolute = writtenFrames + index
                wordIndex = emitRangesUpTo(absolute)
                val length = minOf(maxSamples, samples.size - index)
                val bytes = ClonedVoiceTtsPcm.shortsToLeBytes(samples, index, length)
                val written = callback.audioAvailable(bytes, 0, bytes.size)
                if (written == TextToSpeech.STOPPED) {
                    stop()
                    return false
                }
                if (written != TextToSpeech.SUCCESS) {
                    fail(TextToSpeech.ERROR_OUTPUT)
                    return false
                }
                index += length
            }
            writtenFrames += samples.size.toLong()
            return true
        } catch (_: Throwable) {
            fail(TextToSpeech.ERROR_SYNTHESIS)
            return false
        }
    }

    fun finish() {
        if (finished) return
        if (!started) {
            fail(TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        try {
            if (shouldStop()) {
                stop()
                return
            }
            emitRangesUpTo(Long.MAX_VALUE)
            callback.done()
            finished = true
        } catch (_: Throwable) {
            fail(TextToSpeech.ERROR_SYNTHESIS)
        }
    }

    /** Stop after [start]: [SynthesisCallback.done] only. Before start, no callback calls. */
    fun stop() {
        if (finished) return
        finished = true
        if (!started) return
        try {
            if (!callback.hasFinished()) callback.done()
        } catch (_: Throwable) {
            // The synthesis thread must still return.
        }
    }

    fun fail(code: Int) {
        if (finished) return
        finished = true
        try {
            if (!callback.hasFinished()) {
                callback.error(code)
                callback.done()
            }
        } catch (_: Throwable) {
            // The synthesis thread must still return.
        }
    }

    private fun emitRangesUpTo(frame: Long): Int {
        var i = wordIndex
        while (i < words.size && words[i].startFrame <= frame) {
            val word = words[i]
            callback.rangeStart(word.startFrame.toInt(), word.range.start, word.range.end)
            i++
        }
        return i
    }
}
