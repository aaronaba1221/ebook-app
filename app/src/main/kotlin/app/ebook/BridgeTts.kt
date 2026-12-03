// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.core.model.SeekTo
import app.ebook.feature.reader.SpeechRequest
import app.ebook.feature.reader.TtsEngine

/** The activity fills this in each frame. Every move is one [SeekTo]. */
class BridgeTts : TtsEngine {
    var onStart: (SpeechRequest) -> Unit = {}
    var onPause: () -> Unit = {}
    var onSeekTo: (SeekTo) -> Unit = {}

    override fun start(request: SpeechRequest) = onStart(request)

    override fun pause() = onPause()

    override fun seekTo(target: SeekTo) = onSeekTo(target)
}
