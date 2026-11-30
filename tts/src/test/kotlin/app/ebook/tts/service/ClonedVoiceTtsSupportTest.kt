// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.TextToSpeech
import app.ebook.tts.BundledVoiceState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ClonedVoiceTtsSupportTest {

    @TempDir lateinit var tmp: File

    @Test
    fun usableOnlyWhenEnabledPresentAndSherpaReady() {
        val on = BundledVoiceState(enabled = true, deleted = false)
        assertTrue(ClonedVoiceTtsSupport.isUsable(on, modelPresent = true, sherpaReady = true))
        assertFalse(ClonedVoiceTtsSupport.isUsable(on, modelPresent = false, sherpaReady = true))
        assertFalse(ClonedVoiceTtsSupport.isUsable(on, modelPresent = true, sherpaReady = false))
    }

    @Test
    fun turnedOffInSettingsIsUnavailable() {
        val off = BundledVoiceState(enabled = false, deleted = false)
        assertFalse(off.useBundled)
        assertFalse(ClonedVoiceTtsSupport.isUsable(off, modelPresent = true, sherpaReady = true))
        assertEquals(
            TextToSpeech.LANG_MISSING_DATA,
            ClonedVoiceTtsSupport.languageAvailability("eng", "USA", "", usable = false),
        )
        val data = ClonedVoiceTtsSupport.voiceData(usable = false)
        assertEquals(TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL, data.resultCode)
        assertTrue(data.available.isEmpty())
        assertEquals(listOf("eng-USA"), data.unavailable)
    }

    @Test
    fun deletedInSettingsIsUnavailable() {
        val deleted = BundledVoiceState(enabled = false, deleted = true)
        assertFalse(deleted.useBundled)
        assertFalse(deleted.copyModel)
        assertFalse(ClonedVoiceTtsSupport.isUsable(deleted, modelPresent = true, sherpaReady = true))
    }

    @Test
    fun installedModelWithoutSidecarIsNotPresent() {
        File(tmp, "voice-installed/candidate").mkdirs()
        File(tmp, "voice-installed/candidate/model.ort").writeBytes(byteArrayOf(1, 2, 3))
        assertFalse(ClonedVoiceTtsSupport.installedModelPresent(tmp))
    }

    @Test
    fun voiceDataPassListsEngUsaWhenUsable() {
        val data = ClonedVoiceTtsSupport.voiceData(usable = true)
        assertEquals(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, data.resultCode)
        assertEquals(listOf("eng-USA"), data.available)
        assertTrue(data.unavailable.isEmpty())
    }
}
