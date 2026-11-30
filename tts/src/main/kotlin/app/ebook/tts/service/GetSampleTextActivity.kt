// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

/**
 * Handles `android.speech.tts.engine.GET_SAMPLE_TEXT` for [ClonedVoiceTtsService].
 * Returns a short English sample, with no quality claim, when the request is English
 * (or has no language extra). Other languages are cancelled.
 */
class GetSampleTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = intent?.getStringExtra("language")
        val country = intent?.getStringExtra("country")
        val variant = intent?.getStringExtra("variant")
        val sample = ClonedVoiceTtsLanguage.sampleText(lang, country, variant)
        if (sample == null) {
            setResult(RESULT_CANCELED)
        } else {
            setResult(
                RESULT_OK,
                Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, sample),
            )
        }
        finish()
    }
}
