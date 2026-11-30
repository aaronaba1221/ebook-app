// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import app.ebook.core.model.TextRange
import app.ebook.tts.CandidateVoiceConfig
import app.ebook.tts.EngineUnavailableException
import app.ebook.tts.OnDevicePcmEngine
import app.ebook.tts.SherpaJni
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import app.ebook.tts.frontend.G2pEn
import app.ebook.tts.frontend.LexiconG2pFrontend
import app.ebook.tts.frontend.TxtLexicon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import android.content.Context
import java.io.File

/**
 * The user's cloned Piper/VITS voice (run-5090), labelled **candidate**.
 * Phonemes come from the espeak lexicon plus g2p_en OOV, passed as codepoints
 * (U+E000..U+E004 clusters). The 64 MB `model.ort` is not in git; it is
 * installed by `scripts/sync-voice-model.sh` and packaged when present.
 *
 * Not a quality claim: formal on-device RTF and a listening pass are still
 * outstanding. [displayName] is "Your voice (candidate)".
 */
class OwnerVoiceEngine(
    private val modelDir: File,
    private val config: CandidateVoiceConfig,
    private val frontend: LexiconG2pFrontend,
    private val sherpaJni: SherpaJni = SherpaJni.system(),
    private val synthesizerFactory: () -> CandidateSynthesizer = {
        SherpaCandidateSynthesizer(modelDir, config)
    },
) : OnDevicePcmEngine {
    override val id = "owner-voice"
    override val displayName: String get() = config.displayName
    override val isSyntheticVoice = true
    override val producesPcm = true
    override val sampleRateHz: Int get() = config.sampleRateHz
    override val noiseScale: Float get() = config.noiseScale
    override val noiseW: Float get() = config.noiseW

    private val lock = Any()
    private var synthesizer: CandidateSynthesizer? = null

    override suspend fun isAvailable(): Boolean {
        if (!sherpaJni.isAvailable()) return false
        if (!modelReady()) return false
        return true
    }

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        when (val status = sherpaJni.status()) {
            is SherpaJni.Status.Unavailable -> throw EngineUnavailableException(status.reason)
            is SherpaJni.Status.Ready -> Unit
        }
        if (!modelReady()) {
            throw EngineUnavailableException(
                "Candidate voice model is not installed (${File(modelDir, config.modelFile).path}).",
            )
        }
        val sentences = frontend.phonemizeDetailed(request.text)
        if (sentences.isEmpty()) {
            emit(SpeechEvent.Failed(request.utteranceId, "No pronounceable text"))
            return@flow
        }
        val phonemes = sentences.map { it.codepoints }.toTypedArray()
        val pcm = synchronized(lock) {
            val synth = synthesizer ?: synthesizerFactory().also { synthesizer = it }
            synth.synthesize(phonemes, request.speed)
        }
        emit(SpeechEvent.Started(request.utteranceId))
        val wordPhones = sentences.flatMap { it.wordPhones }
        val words = if (wordPhones.size == WordTimingEstimator.words(request.text).size) {
            WordTimingEstimator.estimateByPhonemeStrings(request.text, pcm.samples.size.toLong(), wordPhones)
        } else {
            WordTimingEstimator.estimate(request.text, pcm.samples.size.toLong())
        }
        for (w in words) {
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(w.range.start, w.range.end), w.startFrame))
        }
        emit(SpeechEvent.Audio(request.utteranceId, pcm.samples, pcm.sampleRateHz))
        emit(SpeechEvent.Done(request.utteranceId))
    }

    override fun close() {
        synchronized(lock) {
            synthesizer?.close()
            synthesizer = null
        }
    }

    private fun modelReady(): Boolean = CandidateVoiceConfig.modelPresent(modelDir, config)

    companion object {
        /**
         * Loads config, lexicon and g2p from [modelDir] / [lexiconFile] / [g2pFile].
         * [modelDir] must contain `manifest.json`, `tokens.txt` and `clusters.json`.
         * `model.ort` may be absent (engine reports unavailable until it is synced).
         */
        fun load(
            modelDir: File,
            lexiconFile: File,
            g2pFile: File?,
            sherpaJni: SherpaJni = SherpaJni.system(),
            synthesizerFactory: (() -> CandidateSynthesizer)? = null,
        ): OwnerVoiceEngine {
            val config = CandidateVoiceConfig.load(modelDir)
            val lexicon = TxtLexicon.load(lexiconFile.inputStream())
            val g2p = if (g2pFile != null && g2pFile.isFile) G2pEn(g2pFile, config.clusters) else null
            val frontend = LexiconG2pFrontend(lexicon, g2p, config.clusters, config.tokenCodepoints)
            return if (synthesizerFactory != null) {
                OwnerVoiceEngine(modelDir, config, frontend, sherpaJni, synthesizerFactory)
            } else {
                OwnerVoiceEngine(modelDir, config, frontend, sherpaJni)
            }
        }

        fun defaultModelDir(filesDir: File): File = File(filesDir, "voice/candidate")
        fun defaultLexiconAsset(): String = "voice/lexicon/lexicon.txt"
        fun defaultG2pAsset(): String = "voice/g2p/checkpoint20.npz"

        /**
         * Installs APK assets into [context].filesDir and loads the candidate engine.
         * Safe to call off the main thread (copies up to ~64 MB on first launch).
         */
        fun fromContext(
            context: Context,
            sherpaJni: SherpaJni = SherpaJni.system(),
            copyModel: Boolean = true,
        ): OwnerVoiceEngine {
            val root = OwnerVoiceAssets.installRoot(context.filesDir)
            OwnerVoiceAssets.install(context.assets, root, copyModel = copyModel)
            return load(
                modelDir = File(root, "candidate"),
                lexiconFile = File(root, "lexicon/lexicon.txt"),
                g2pFile = File(root, "g2p/checkpoint20.npz"),
                sherpaJni = sherpaJni,
            )
        }

        fun deleteInstalled(filesDir: File): Boolean =
            OwnerVoiceAssets.deleteInstalledModel(OwnerVoiceAssets.installRoot(filesDir))
    }
}
