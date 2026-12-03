// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.SeekTo

/** Records narration calls. It never speaks. Every move is one [SeekTo]. */
class FakeTts : TtsEngine {
    val starts = mutableListOf<SpeechRequest>()
    val seeks = mutableListOf<SeekTo>()
    var pauses = 0
    var playheadFrame = 0L
    var playing = false

    override fun start(request: SpeechRequest) {
        starts += request
        playing = true
    }

    override fun pause() {
        pauses += 1
        playing = false
    }

    override fun seekTo(target: SeekTo) {
        seeks += target
        playheadFrame = target.frame ?: 0L
    }
}
