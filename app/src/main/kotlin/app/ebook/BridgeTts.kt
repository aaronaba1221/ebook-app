// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.core.model.SentenceStep
import app.ebook.feature.reader.SpeechRequest
import app.ebook.feature.reader.TtsEngine

/** The activity fills these in each frame. [ReaderSession] is the only caller. */
class BridgeTts : TtsEngine {
    var onStart: (SpeechRequest) -> Unit = {}
    var onPause: () -> Unit = {}
    var onSeek: (SpeechRequest) -> Unit = {}
    var onSkip: (SentenceStep) -> Unit = {}

    override fun start(request: SpeechRequest) = onStart(request)

    override fun pause() = onPause()

    override fun seek(request: SpeechRequest) = onSeek(request)

    override fun skip(step: SentenceStep) = onSkip(step)
}
