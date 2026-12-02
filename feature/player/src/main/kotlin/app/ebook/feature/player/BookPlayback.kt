// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.model.TextRange
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.ReadAloudPlaybackController
import app.ebook.tts.playback.ReadAloudSession

/**
 * Starts read-aloud through [ReadAloudPlaybackController]. PCM from the engine is written
 * to the controller's [app.ebook.tts.playback.PcmSink] by [app.ebook.tts.playback.LookaheadSynthesisQueue].
 * System TTS still plays itself; this does not change the phone's default engine.
 */
object BookPlayback {
    fun session(
        title: String,
        voiceKind: ReadAloudVoiceKind,
        requests: List<SpeechRequest>,
        chapterTitle: String? = null,
        bookId: String? = null,
        ranges: List<TextRange>? = null,
    ): ReadAloudSession =
        ReadAloudSession(
            bookTitle = title.ifBlank { "Book" },
            chapterTitle = chapterTitle,
            voiceKind = voiceKind,
            bookId = bookId,
            sentences = requests.mapIndexed { index, request ->
                QueuedSentence(index, request, ranges?.getOrNull(index) ?: TextRange(0, request.text.length))
            },
        )

    fun start(controller: ReadAloudPlaybackController, session: ReadAloudSession): Boolean {
        controller.load(session)
        return controller.play()
    }
}
