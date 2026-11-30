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
 *
 * [TimedSpeechEngine] calls [ownerFactory] in its constructor. A corrupt
 * sidecar or other init failure must not escape: it is reported to
 * [onOwnerInitFailed], the owner voice is marked unavailable, and the
 * caller gets system TTS.
 */
internal object ReadAloudEngineResolver {

    suspend fun resolve(
        useBundledVoice: Boolean,
        ownerFactory: () -> SpeechEngine,
        systemFactory: () -> SpeechEngine,
        onOwnerInitFailed: (Throwable) -> Unit = {},
    ): ReadAloudEngineSelection {
        if (useBundledVoice) {
            val owner = try {
                TimedSpeechEngine(factory = ownerFactory)
            } catch (t: Throwable) {
                onOwnerInitFailed(t)
                null
            }
            if (owner != null) {
                val picked = SpeechEngineRegistry(listOf(owner)).pick()
                if (picked === owner) {
                    return ReadAloudEngineSelection(engine = owner, ownerVoiceAvailable = true)
                }
                owner.close()
            }
        }
        return ReadAloudEngineSelection(engine = systemFactory(), ownerVoiceAvailable = false)
    }
}
