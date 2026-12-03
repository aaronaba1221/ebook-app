// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.Locator
import app.ebook.core.model.NarrationGate
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.SentenceStep

/** What the narration engine is asked to speak. A page turn never builds one of these for [TtsEngine.start]. */
data class SpeechRequest(
    val source: NarrationSource?,
    val text: String,
    val title: String?,
    val locator: Locator,
)

/**
 * The only object that starts narration. [start] is source-tagged and goes through [NarrationGate].
 * Page turns are not a source: [NarrationGate.startsSpeech] on a [PageTurn] is false, and this
 * class has no start method that accepts one.
 */
class SpeechController(private val engine: TtsEngine) {
    fun start(source: NarrationSource, request: SpeechRequest): Boolean {
        if (!NarrationGate.startsSpeech(source)) return false
        engine.start(request.copy(source = source))
        return true
    }

    fun pause() = engine.pause()

    /** Moves an utterance that is already playing. This does not start a stopped voice. */
    fun seek(request: SpeechRequest) = engine.seek(request)

    fun skip(forward: Boolean) = engine.skip(NarrationGate.playBar(forward))
}

interface TtsEngine {
    fun start(request: SpeechRequest)
    fun pause()
    fun seek(request: SpeechRequest)
    fun skip(step: SentenceStep)
}
