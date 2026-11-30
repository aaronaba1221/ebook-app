// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * JVM tests for the reject-synthesis contract. [ClonedVoiceTtsService] cannot be constructed
 * here: [android.speech.tts.TextToSpeechService] needs a Context. The service delegates
 * error paths to [ClonedVoiceTtsRejection].
 */
class ClonedVoiceTtsRejectionTest {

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

    @Test
    fun rejectAcceptsACustomErrorCode() {
        val callback = RecordingSynthesisCallback()
        ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_SYNTHESIS)
        assertEquals(
            listOf("error:${TextToSpeech.ERROR_SYNTHESIS}", "done"),
            callback.calls,
        )
        assertFalse(callback.producedAudio)
    }
}
