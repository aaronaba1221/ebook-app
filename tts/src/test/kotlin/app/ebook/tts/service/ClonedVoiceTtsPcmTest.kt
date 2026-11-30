// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.media.AudioFormat
import android.speech.tts.TextToSpeech
import app.ebook.core.model.TextRange
import app.ebook.tts.WordTimingEstimator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClonedVoiceTtsPcmTest {

    @Test
    fun shortsToLeBytesIsLittleEndian() {
        val samples = shortArrayOf(0x1122, (-2).toShort())
        val bytes = ClonedVoiceTtsPcm.shortsToLeBytes(samples, 0, 2)
        assertEquals(listOf(0x22, 0x11, 0xFE, 0xFF).map { it.toByte() }, bytes.toList())
    }

    @Test
    fun streamStartsAtTheRequestedRateEmitsRangesAndDone() {
        val samples = shortArrayOf(1, 2, 3, 4, 5)
        val words = listOf(
            WordTimingEstimator.TimedWord(TextRange(0, 3), startFrame = 0, endFrame = 2, phonemeCount = 1),
            WordTimingEstimator.TimedWord(TextRange(4, 7), startFrame = 2, endFrame = 5, phonemeCount = 1),
        )
        val callback = RecordingSynthesisCallback(bufferSize = 4) // 2 samples per chunk
        val result = ClonedVoiceTtsPcm.stream(callback, samples, 22_050, words) { false }
        assertEquals(TextToSpeech.SUCCESS, result)
        assertEquals("start:22050:${AudioFormat.ENCODING_PCM_16BIT}:1", callback.calls.first())
        assertTrue(callback.calls.contains("rangeStart:0:0:3"))
        assertTrue(callback.calls.contains("rangeStart:2:4:7"))
        assertTrue(callback.calls.any { it.startsWith("audioAvailable:") })
        assertEquals("done", callback.calls.last())
        assertTrue(callback.hasStarted())
        assertTrue(callback.hasFinished())
        assertEquals(10, callback.receivedBytes.size)
    }

    @Test
    fun stopBeforeStartProducesNoAudio() {
        val callback = RecordingSynthesisCallback()
        val result = ClonedVoiceTtsPcm.stream(
            callback,
            shortArrayOf(1, 2, 3),
            22_050,
            emptyList(),
        ) { true }
        assertEquals(TextToSpeech.STOPPED, result)
        assertTrue(callback.calls.isEmpty())
        assertFalse(callback.producedAudio)
        assertFalse(callback.hasStarted())
    }

    @Test
    fun stopAfterStartCallsDoneAndStopsStreaming() {
        val samples = ShortArray(20) { it.toShort() }
        val callback = RecordingSynthesisCallback(bufferSize = 4)
        var chunks = 0
        val result = ClonedVoiceTtsPcm.stream(callback, samples, 16_000, emptyList()) {
            // Allow start, then stop after the first audio chunk is requested via shouldStop
            // after start has happened. The first shouldStop is before start (false),
            // subsequent checks can trip after we have started.
            if (!callback.hasStarted()) {
                false
            } else {
                chunks += 1
                chunks > 1
            }
        }
        assertEquals(TextToSpeech.STOPPED, result)
        assertTrue(callback.hasStarted())
        assertTrue(callback.hasFinished())
        assertEquals("done", callback.calls.last())
        assertFalse(callback.calls.any { it.startsWith("error") })
        val audioCalls = callback.calls.count { it.startsWith("audioAvailable:") }
        assertTrue(audioCalls in 1..2, "expected early stop, audioCalls=$audioCalls")
    }

    @Test
    fun failedStartRejectsWithoutAudio() {
        val callback = RecordingSynthesisCallback(startResult = TextToSpeech.ERROR)
        val result = ClonedVoiceTtsPcm.stream(callback, shortArrayOf(1), 22_050, emptyList()) { false }
        assertEquals(TextToSpeech.ERROR, result)
        assertFalse(callback.producedAudio)
        assertTrue(callback.calls.contains("error:${TextToSpeech.ERROR_OUTPUT}"))
        assertEquals("done", callback.calls.last())
    }
}
