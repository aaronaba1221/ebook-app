// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.SentenceStep

/** Records narration calls. It never speaks. */
class FakeTts : TtsEngine {
    val starts = mutableListOf<SpeechRequest>()
    val seeks = mutableListOf<SpeechRequest>()
    val skips = mutableListOf<SentenceStep>()
    var pauses = 0

    override fun start(request: SpeechRequest) {
        starts += request
    }

    override fun pause() {
        pauses += 1
    }

    override fun seek(request: SpeechRequest) {
        seeks += request
    }

    override fun skip(step: SentenceStep) {
        skips += step
    }
}
