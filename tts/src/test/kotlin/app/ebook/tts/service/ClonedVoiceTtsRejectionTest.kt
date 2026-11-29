// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * JVM tests for the Q1 reject-synthesis contract. [ClonedVoiceTtsService] cannot be constructed
 * here: [android.speech.tts.TextToSpeechService] needs a Context. The service delegates
 * [android.speech.tts.TextToSpeechService.onIsLanguageAvailable],
 * [android.speech.tts.TextToSpeechService.onLoadLanguage], and
 * [android.speech.tts.TextToSpeechService.onSynthesizeText] to [ClonedVoiceTtsRejection].
 */
class ClonedVoiceTtsRejectionTest {

    @Test
    fun languageQueriesAreNotSupported() {
        assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, ClonedVoiceTtsRejection.languageResult)
    }

    @Test
    fun rejectCallsErrorThenDoneAndNeverProducesAudio() {
        val callback = RecordingSynthesisCallback()
        ClonedVoiceTtsRejection.reject(callback)
        assertEquals(
            listOf("error:${TextToSpeech.ERROR_NOT_INSTALLED_YET}", "done"),
            callback.calls,
        )
        assertEquals(TextToSpeech.ERROR_NOT_INSTALLED_YET, ClonedVoiceTtsRejection.synthesisErrorCode)
        assertFalse(callback.producedAudio)
        assertFalse(callback.hasStarted())
        assertTrue(callback.hasFinished())
    }
}

private class RecordingSynthesisCallback : SynthesisCallback {
    val calls = mutableListOf<String>()
    var producedAudio: Boolean = false
        private set
    private var started = false
    private var finished = false

    override fun getMaxBufferSize(): Int = 8192

    override fun start(sampleRateInHz: Int, audioFormat: Int, channelCount: Int): Int {
        started = true
        producedAudio = true
        calls += "start:$sampleRateInHz:$audioFormat:$channelCount"
        return TextToSpeech.ERROR
    }

    override fun audioAvailable(buffer: ByteArray?, offset: Int, length: Int): Int {
        producedAudio = true
        calls += "audioAvailable:$offset:$length"
        return TextToSpeech.ERROR
    }

    override fun done(): Int {
        finished = true
        calls += "done"
        return TextToSpeech.SUCCESS
    }

    override fun error() {
        calls += "error"
    }

    override fun error(errorCode: Int) {
        calls += "error:$errorCode"
    }

    override fun hasStarted(): Boolean = started

    override fun hasFinished(): Boolean = finished
}
