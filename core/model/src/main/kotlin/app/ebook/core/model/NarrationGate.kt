// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/** Why speech is allowed to start. A page turn is not one of these. */
enum class NarrationSource {
    PLAY_BUTTON,
    MEDIA_KEY,
    TAP_WORD,
    AUTO_FOLLOW,
}

/** Chevrons, swipes, keys, and edge taps. None of these start speech. */
enum class PageTurn {
    CHEVRON,
    SWIPE,
    KEY,
    EDGE_TAP,
}

/**
 * What a manual page turn does to narration that may already be running.
 * It never starts speech that was stopped.
 */
enum class TurnWhileSpeaking {
    /** Idle. Move the page and leave the resume point on its first word. */
    MOVE,

    /** Speaking, setting off. Pause and leave the resume point on the new page. */
    PAUSE,

    /** Speaking, setting on. Seek to the first word and keep playing. */
    SEEK,
}

/** The play bar steps one sentence. It does not turn a page. */
enum class SentenceStep {
    BACK,
    FORWARD,
}

object NarrationGate {
    fun startsSpeech(source: NarrationSource): Boolean = true

    fun startsSpeech(turn: PageTurn): Boolean = false

    fun startsSpeech(turn: TurnWhileSpeaking): Boolean = false

    fun onPageTurn(speaking: Boolean, continueWhenTurning: Boolean): TurnWhileSpeaking = when {
        !speaking -> TurnWhileSpeaking.MOVE
        continueWhenTurning -> TurnWhileSpeaking.SEEK
        else -> TurnWhileSpeaking.PAUSE
    }

    fun playBar(forward: Boolean): SentenceStep =
        if (forward) SentenceStep.FORWARD else SentenceStep.BACK

    /** First word of the page that sits at [fraction] through the current text. */
    fun resumeChar(textLength: Int, fraction: Float): Int {
        if (textLength <= 0) return 0
        return (textLength * fraction.coerceIn(0f, 1f)).toInt().coerceIn(0, textLength - 1)
    }
}

/**
 * Each PDF narration start takes a new token. An older loop sees [isCurrent] fail
 * and must stop, so two taps cannot speak two pages at once.
 */
class NarrationRuns {
    private var token = 0

    fun open(): Int {
        token += 1
        return token
    }

    fun isCurrent(id: Int): Boolean = id == token
}
