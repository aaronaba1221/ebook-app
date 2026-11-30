// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import app.ebook.tts.WordTimingEstimator

/**
 * Streams 16-bit little-endian mono PCM into a [SynthesisCallback] and emits
 * [SynthesisCallback.rangeStart] markers from [WordTimingEstimator] so clients
 * receive [android.speech.tts.UtteranceProgressListener.onRangeStart].
 *
 * [android.speech.tts.TextToSpeechService.onSynthesizeText] must be synchronous
 * and must not retain [callback]. Callers must not invoke this after returning.
 * If [shouldStop] becomes true after [SynthesisCallback.start], this calls
 * [SynthesisCallback.done] and returns without further audio.
 */
object ClonedVoiceTtsPcm {
    const val CHANNELS = 1
    const val BYTES_PER_SAMPLE = 2

    fun shortsToLeBytes(samples: ShortArray, offset: Int, length: Int): ByteArray {
        require(offset >= 0 && length >= 0 && offset + length <= samples.size) {
            "offset=$offset length=$length size=${samples.size}"
        }
        val out = ByteArray(length * BYTES_PER_SAMPLE)
        var j = 0
        for (i in offset until offset + length) {
            val value = samples[i].toInt()
            out[j++] = (value and 0xFF).toByte()
            out[j++] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * @return [TextToSpeech.SUCCESS] if the utterance finished, [TextToSpeech.STOPPED]
     * if [shouldStop] fired, or [TextToSpeech.ERROR] if the callback failed.
     * Never throws out to the caller for callback or stop failures.
     */
    fun stream(
        callback: SynthesisCallback,
        samples: ShortArray,
        sampleRateHz: Int,
        words: List<WordTimingEstimator.TimedWord>,
        shouldStop: () -> Boolean,
    ): Int {
        if (shouldStop()) return TextToSpeech.STOPPED
        val start = try {
            callback.start(sampleRateHz, AudioFormat.ENCODING_PCM_16BIT, CHANNELS)
        } catch (t: Throwable) {
            rejectAfterFailure(callback, TextToSpeech.ERROR_OUTPUT)
            return TextToSpeech.ERROR
        }
        if (start != TextToSpeech.SUCCESS) {
            rejectAfterFailure(callback, TextToSpeech.ERROR_OUTPUT)
            return TextToSpeech.ERROR
        }
        val maxBytes = try {
            callback.maxBufferSize
        } catch (_: Throwable) {
            8192
        }.coerceAtLeast(BYTES_PER_SAMPLE)
        val maxSamples = (maxBytes / BYTES_PER_SAMPLE).coerceAtLeast(1)
        var index = 0
        var wordIndex = 0
        try {
            while (index < samples.size) {
                if (shouldStop()) {
                    callback.done()
                    return TextToSpeech.STOPPED
                }
                wordIndex = emitRangesUpTo(callback, words, wordIndex, index.toLong())
                val length = minOf(maxSamples, samples.size - index)
                val bytes = shortsToLeBytes(samples, index, length)
                val written = callback.audioAvailable(bytes, 0, bytes.size)
                if (written != TextToSpeech.SUCCESS) {
                    rejectAfterFailure(callback, TextToSpeech.ERROR_OUTPUT)
                    return TextToSpeech.ERROR
                }
                index += length
            }
            emitRangesUpTo(callback, words, wordIndex, Long.MAX_VALUE)
            if (shouldStop()) {
                callback.done()
                return TextToSpeech.STOPPED
            }
            callback.done()
            return TextToSpeech.SUCCESS
        } catch (t: Throwable) {
            rejectAfterFailure(callback, TextToSpeech.ERROR_SYNTHESIS)
            return TextToSpeech.ERROR
        }
    }

    private fun emitRangesUpTo(
        callback: SynthesisCallback,
        words: List<WordTimingEstimator.TimedWord>,
        fromIndex: Int,
        frame: Long,
    ): Int {
        var i = fromIndex
        while (i < words.size && words[i].startFrame <= frame) {
            val word = words[i]
            callback.rangeStart(word.startFrame.toInt(), word.range.start, word.range.end)
            i++
        }
        return i
    }

    private fun rejectAfterFailure(callback: SynthesisCallback, code: Int) {
        try {
            if (!callback.hasFinished()) {
                callback.error(code)
                callback.done()
            }
        } catch (_: Throwable) {
            // Best-effort; the synthesis thread must still return.
        }
    }
}
