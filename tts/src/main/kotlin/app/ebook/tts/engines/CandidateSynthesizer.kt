// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.tts.CandidateVoiceConfig
import app.ebook.tts.ThermalInferencePolicy
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/** 16-bit mono PCM from one phonemized utterance. */
class CandidatePcm(val samples: ShortArray, val sampleRateHz: Int)

fun interface CandidateSynthesizer : AutoCloseable {
    fun synthesize(phonemeCodepoints: Array<IntArray>, speed: Float): CandidatePcm
    override fun close() {}
}

/**
 * sherpa-onnx OfflineTts over `model.ort` (min-ORT). Construct only after
 * [app.ebook.tts.SherpaJni.isAvailable] is true and [modelDir] contains the
 * sha256-verified model.
 */
class SherpaCandidateSynthesizer(
    modelDir: File,
    private val config: CandidateVoiceConfig,
    /**
     * Shipping default is 2. [app.ebook.tts.ThermalInferencePolicy] passes 1 at
     * MODERATE or hotter. Do not default this to 4.
     */
    numThreads: Int = ThermalInferencePolicy.COOL_THREADS,
) : CandidateSynthesizer {
    private val tts: OfflineTts

    init {
        val model = File(modelDir, config.modelFile)
        val tokens = File(modelDir, config.tokensFile)
        val vits = OfflineTtsVitsModelConfig(
            model = model.path,
            tokens = tokens.path,
            lexicon = "",
            noiseScale = config.noiseScale,
            noiseScaleW = config.noiseW,
            lengthScale = config.lengthScale,
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vits,
            numThreads = numThreads,
            debug = false,
            provider = "cpu",
        )
        tts = OfflineTts(
            assetManager = null,
            config = OfflineTtsConfig(
                model = modelConfig,
                maxNumSentences = 1,
                silenceScale = 0.2f,
            ),
        )
    }

    override fun synthesize(phonemeCodepoints: Array<IntArray>, speed: Float): CandidatePcm {
        val g = GenerationConfig()
        g.sid = 0
        // sherpa 2.0.3 sets length_scale = 1/speed when speed != 1, which would
        // replace the model's 1.08. Map the UI rate so 1.0 keeps 1.08 and other
        // rates land on 1.08/rate.
        g.speed = SherpaSpeed.engineSpeed(speed, config.lengthScale)
        g.silenceScale = 0.2f
        g.phonemeCodepoints = phonemeCodepoints
        val audio = tts.generateWithConfig("", g)
        return CandidatePcm(floatToPcm16(audio.samples), audio.sampleRate)
    }

    override fun close() {
        tts.release()
    }

    companion object {
        fun floatToPcm16(samples: FloatArray): ShortArray {
            val out = ShortArray(samples.size)
            for (i in samples.indices) {
                val s = samples[i]
                val v = (s * 32767f).toInt().coerceIn(-32768, 32767)
                out[i] = v.toShort()
            }
            return out
        }
    }
}
