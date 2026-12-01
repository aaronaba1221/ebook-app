// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

/**
 * One blocking native call, typically a single `generateWithConfig`.
 *
 * [app.ebook.tts.engines.TimedSpeechEngine] installs a runner that submits [call]
 * to [app.ebook.tts.playback.BoundedNativeDispatcher] with the 15 s timeout.
 * The inline runner is for unit tests that drive [OwnerVoiceEngine] directly.
 * Callers must not wrap a whole multi-clause request in one [call].
 */
interface ClauseNativeRunner {
    suspend fun <T> call(block: () -> T): T

    companion object {
        val Inline: ClauseNativeRunner = object : ClauseNativeRunner {
            override suspend fun <T> call(block: () -> T): T = block()
        }
    }
}

/**
 * Engine whose JNI work is a sequence of [ClauseNativeRunner] calls rather than
 * one blocking `speak()` for the whole request.
 */
interface ClauseNativeCalls {
    fun bindNativeCalls(runner: ClauseNativeRunner)
}
