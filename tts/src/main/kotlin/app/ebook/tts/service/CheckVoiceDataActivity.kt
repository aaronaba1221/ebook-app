// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.app.Activity
import android.os.Bundle

/**
 * Handles `android.speech.tts.engine.CHECK_TTS_DATA` for [ClonedVoiceTtsService].
 * Reports `eng-USA` as available only when the bundled voice is usable; otherwise
 * it is listed as unavailable and the result is `CHECK_VOICE_DATA_FAIL`.
 */
class CheckVoiceDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = ClonedVoiceTtsSupport.readStateBlocking(this)
        val data = ClonedVoiceTtsSupport.voiceData(this, state)
        setResult(data.resultCode, data.toIntent())
        finish()
    }
}
