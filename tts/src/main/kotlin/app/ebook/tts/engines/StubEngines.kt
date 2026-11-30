// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.EngineUnavailableException
import app.ebook.tts.OnDevicePcmEngine
import app.ebook.tts.SherpaJni
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * STUB. The user's own voice: Echo's Piper/VITS fine-tune exported to ONNX (release/<voice>.onnx + .onnx.json +
 * tokens.txt with the private-use vowel mapping U+E000..U+E004), run with sherpa-onnx v2.0.3 (Apache-2.0).
 * Phonemes come from our Kotlin frontend (normaliser -> lexicon -> overrides -> heteronyms -> OOV fallback) and are
 * passed as phoneme codepoints, because sherpa-onnx v2 has no English G2P.
 *
 * Not wired: needs the sherpa-onnx AAR (source build for F-Droid) and the trained model (5090 run in progress).
 * Base model en_US-hifi_tts_92-medium is CC BY 4.0: attribution is in the notices screen.
 */
class OwnerVoiceEngine(
    private val modelDir: File,
    override val sampleRateHz: Int = 22_050,
    override val noiseScale: Float = 0.5f,
    override val noiseW: Float = 0.333f,
    private val sherpaJni: SherpaJni = SherpaJni.system(),
) : OnDevicePcmEngine {
    override val id = "owner-voice"
    override val displayName = "Your voice"
    override val isSyntheticVoice = true
    override val producesPcm = true

    override suspend fun isAvailable(): Boolean {
        if (!sherpaJni.isAvailable()) return false
        // TODO(sherpa-onnx): File(modelDir, "<voice>.onnx").isFile && runtime loaded
        return false
    }

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        when (val status = sherpaJni.status()) {
            is SherpaJni.Status.Unavailable -> throw EngineUnavailableException(status.reason)
            is SherpaJni.Status.Ready ->
                throw EngineUnavailableException("Owner voice is not wired yet (model dir: ${modelDir.path})")
        }
    }

    override fun close() = Unit
}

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
