// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.EngineUnavailableException
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** STUB. Kokoro (Apache-2.0 weights, preset voices, no cloning) via sherpa-onnx. Stretch goal per roadmap. */
class KokoroEngine : SpeechEngine {
    override val id = "kokoro"
    override val displayName = "Kokoro (stock voice)"
    override val isSyntheticVoice = true
    override val producesPcm = true

    override suspend fun isAvailable(): Boolean = false

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        throw EngineUnavailableException("Kokoro is a stretch goal and not bundled")
    }

    override fun close() = Unit
}
