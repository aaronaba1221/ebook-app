// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEngineRegistry
import app.ebook.tts.engines.TimedSpeechEngine

/** Result of choosing a read-aloud engine for the current bundled-voice preference. */
data class ReadAloudEngineSelection(
    val engine: SpeechEngine,
    val ownerVoiceAvailable: Boolean,
)

/**
 * Picks the in-app read-aloud engine used by [ReadAloudPlaybackService].
 *
 * Preference order follows [SpeechEngineRegistry] / DESIGN.md §12: the bundled
 * owner voice when it is enabled and available, otherwise system TTS. The
 * Kokoro stub is not on this path (it is never available). System TTS is
 * constructed only when the owner voice is not used, so a working owner voice
 * does not also start the device engine.
 */
internal object ReadAloudEngineResolver {

    suspend fun resolve(
        useBundledVoice: Boolean,
        ownerFactory: () -> SpeechEngine,
        systemFactory: () -> SpeechEngine,
    ): ReadAloudEngineSelection {
        if (useBundledVoice) {
            val owner = TimedSpeechEngine(factory = ownerFactory)
            val picked = SpeechEngineRegistry(listOf(owner)).pick()
            if (picked === owner) {
                return ReadAloudEngineSelection(engine = owner, ownerVoiceAvailable = true)
            }
            owner.close()
        }
        return ReadAloudEngineSelection(engine = systemFactory(), ownerVoiceAvailable = false)
    }
}
