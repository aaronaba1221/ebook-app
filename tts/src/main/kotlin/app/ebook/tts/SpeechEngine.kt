// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import kotlinx.coroutines.flow.Flow
import java.util.Locale

/** One sentence (or short paragraph) to speak. [text] is already normalised (see :core:text). */
data class SpeechRequest(
    val utteranceId: String,
    val text: String,
    val locale: Locale = Locale.US,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
)

/** Events from an engine for one [SpeechRequest]. Ranges are half-open UTF-16 offsets into [SpeechRequest.text]. */
sealed interface SpeechEvent {
    val utteranceId: String

    data class Started(override val utteranceId: String) : SpeechEvent

    /** Word about to be heard. [atFrame] = PCM frame offset for PCM engines, null when the engine plays itself. */
    data class WordRange(override val utteranceId: String, val range: TextRange, val atFrame: Long? = null) : SpeechEvent

    /** 16-bit mono PCM chunk (PCM engines only; the player feeds it to Media3). */
    class Audio(override val utteranceId: String, val samples: ShortArray, val sampleRateHz: Int) : SpeechEvent

    data class Done(override val utteranceId: String) : SpeechEvent

    data class Failed(override val utteranceId: String, val reason: String) : SpeechEvent
}

/**
 * A read-aloud engine. Implementations: [app.ebook.tts.engines.OwnerVoiceEngine] (the user's own trained voice,
 * sherpa-onnx), [app.ebook.tts.engines.KokoroEngine] (stretch goal), [app.ebook.tts.engines.SystemTtsEngine]
 * (android.speech.tts fallback for phones too slow for on-device synthesis, roadmap v0.4).
 */
interface SpeechEngine : AutoCloseable {
    val id: String
    val displayName: String

    /** True for generated voices: the UI must show the "AI voice" label (disclosure rule). */
    val isSyntheticVoice: Boolean

    /** True if the engine returns PCM ([SpeechEvent.Audio]); false if it plays audio itself (system TTS). */
    val producesPcm: Boolean

    suspend fun isAvailable(): Boolean

    /** Cold flow: collecting starts synthesis, cancelling stops it. Ends after [SpeechEvent.Done] or [SpeechEvent.Failed]. */
    fun speak(request: SpeechRequest): Flow<SpeechEvent>
}

class EngineUnavailableException(message: String) : IllegalStateException(message)

/** Picks the first available engine in preference order (owner voice, then Kokoro, then system). */
class SpeechEngineRegistry(private val enginesInPreferenceOrder: List<SpeechEngine>) {
    suspend fun pick(preferredId: String? = null): SpeechEngine? {
        enginesInPreferenceOrder.firstOrNull { it.id == preferredId }?.let { if (it.isAvailable()) return it }
        return enginesInPreferenceOrder.firstOrNull { it.isAvailable() }
    }
}

/**
 * On-device PCM engine (sherpa-onnx running a Piper/VITS model). Inference defaults are the
 * product values used for the 5090 fine-tune eval: [noiseScale] 0.5, [noiseW] 0.333.
 * Phonemes are passed as codepoints (U+E000..U+E004 for aɪ aʊ eɪ oʊ ɔɪ).
 *
 * The Kotlin sherpa-onnx 2.0.3 binding does not provide word timings; callers must attach a
 * [WordTimingEstimator] map.
 */
interface OnDevicePcmEngine : SpeechEngine {
    val sampleRateHz: Int
    val noiseScale: Float
    val noiseW: Float
}
