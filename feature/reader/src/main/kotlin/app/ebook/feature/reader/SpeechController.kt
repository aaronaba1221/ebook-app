// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.Locator
import app.ebook.core.model.NarrationGate
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.SeekTo
import app.ebook.core.model.SentenceStep

/** What the narration engine is asked to speak. A page turn never builds one of these for [TtsEngine.start]. */
data class SpeechRequest(
    val source: NarrationSource?,
    val text: String,
    val title: String?,
    val locator: Locator,
    /** Play from [locator]'s character offset, including 0, instead of resuming the previous playhead. */
    val startAtLocator: Boolean = false,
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

    /** The one seek. A page-turn seek and a sentence skip both call this. */
    fun seekTo(target: SeekTo) = engine.seekTo(target)

    fun seek(request: SpeechRequest) = seekTo(
        SeekTo(request.locator.sentenceIndex(), request.locator.charOffset()),
    )

    fun skip(forward: Boolean, fromSentence: Int) {
        val step = NarrationGate.playBar(forward)
        val index = when (step) {
            SentenceStep.BACK -> (fromSentence - 1).coerceAtLeast(0)
            SentenceStep.FORWARD -> fromSentence + 1
        }
        seekTo(SeekTo(index))
    }
}

interface TtsEngine {
    fun start(request: SpeechRequest)
    fun pause()
    fun seekTo(target: SeekTo)
}
