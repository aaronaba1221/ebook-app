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
import app.ebook.tts.ThermalInferencePolicy
import app.ebook.tts.WordTimingEstimator
import app.ebook.tts.frontend.ClauseAudioStitcher
import app.ebook.tts.frontend.ClauseSplitter
import app.ebook.tts.frontend.G2pEn
import app.ebook.tts.frontend.LexiconG2pFrontend
import app.ebook.tts.frontend.SentenceSplitter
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
 *
 * A sentence from [SentenceSplitter] stays one seek / highlight unit. When that
 * sentence is longer than about 120 characters or about 6 s of audio,
 * [ClauseSplitter] cuts it and each clause is one `generateWithConfig` call.
 * Clause PCM is stitched and word timings are shifted back onto the sentence.
 *
 * Inference threads follow [thermalPolicy]: 2 when cool, 1 at MODERATE or
 * hotter. The native session is rebuilt only on the next clause whose thread
 * count differs, never from the thermal callback itself. The 15 s JNI timeout
 * stays on [TimedSpeechEngine]; this class only logs a generate that exceeds 5 s.
 */
class OwnerVoiceEngine(
    private val modelDir: File,
    private val config: CandidateVoiceConfig,
    private val frontend: LexiconG2pFrontend,
    private val sherpaJni: SherpaJni = SherpaJni.system(),
    private val synthesizerFactory: (Int) -> CandidateSynthesizer = { threads ->
        SherpaCandidateSynthesizer(modelDir, config, numThreads = threads)
    },
    private val thermalPolicy: ThermalInferencePolicy = ThermalInferencePolicy(),
    private val nanoTime: () -> Long = System::nanoTime,
    private val slowGenerateLogger: SlowGenerateLogger = SlowGenerateLogger.androidLog(),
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
    private var synthesizerThreads: Int = -1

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
        val spans = SentenceSplitter.spans(request.text)
        if (spans.isEmpty()) {
            emit(SpeechEvent.Failed(request.utteranceId, "No pronounceable text"))
            return@flow
        }
        val pcm = ShortArrayBuffer()
        val words = ArrayList<WordTimingEstimator.TimedWord>()
        var sampleRate = config.sampleRateHz
        var anyAudio = false
        for (span in spans) {
            val sentence = request.text.substring(span.start, span.end)
            val preview = frontend.phonemizeSpan(sentence)
            if (preview.codepoints.isEmpty()) continue
            val phonemeCount = preview.wordPhones.sumOf { WordTimingEstimator.phonemeTokenCount(it) }
            val clauses = ClauseSplitter.split(
                sentence = sentence,
                lengthScale = config.lengthScale,
                speed = request.speed,
                phonemeCount = phonemeCount,
            )
            val parts = ArrayList<ClauseAudioStitcher.Part>(clauses.size)
            for (clause in clauses) {
                val phones = if (clauses.size == 1 && clause.text == sentence) {
                    preview
                } else {
                    frontend.phonemizeSpan(clause.text)
                }
                if (phones.codepoints.isEmpty()) continue
                val generated = generateClause(phones.codepoints, request.speed)
                sampleRate = generated.sampleRateHz
                val counts = phones.wordPhones.map { WordTimingEstimator.phonemeTokenCount(it) }
                parts.add(ClauseAudioStitcher.Part(clause, generated.samples, counts))
                anyAudio = true
            }
            if (parts.isEmpty()) continue
            val stitched = ClauseAudioStitcher.stitch(
                sentence = sentence,
                parts = parts,
                sampleRateHz = sampleRate,
                utteranceId = request.utteranceId,
            )
            val frameBase = pcm.size.toLong()
            pcm.append(stitched.samples)
            for (word in stitched.timing.words) {
                words.add(
                    word.copy(
                        range = TextRange(span.start + word.range.start, span.start + word.range.end),
                        startFrame = frameBase + word.startFrame,
                        endFrame = frameBase + word.endFrame,
                    ),
                )
            }
        }
        if (!anyAudio) {
            emit(SpeechEvent.Failed(request.utteranceId, "No pronounceable text"))
            return@flow
        }
        emit(SpeechEvent.Started(request.utteranceId))
        for (word in words) {
            emit(SpeechEvent.WordRange(request.utteranceId, TextRange(word.range.start, word.range.end), word.startFrame))
        }
        emit(SpeechEvent.Audio(request.utteranceId, pcm.toShortArray(), sampleRate))
        emit(SpeechEvent.Done(request.utteranceId))
    }

    /**
     * One `generateWithConfig` for this clause. Reads [thermalPolicy] here, not
     * from the thermal callback, and replaces the native session only when the
     * applied thread count changed.
     */
    private fun generateClause(codepoints: IntArray, speed: Float): CandidatePcm {
        synchronized(lock) {
            val snapshot = thermalPolicy.snapshot()
            val synth = synthesizerFor(snapshot.numThreads)
            val start = nanoTime()
            val pcm = synth.synthesize(arrayOf(codepoints), speed)
            val elapsedMs = (nanoTime() - start) / 1_000_000L
            if (elapsedMs > SLOW_JNI_GENERATE_MS) {
                slowGenerateLogger.onSlow(elapsedMs, thermalPolicy.snapshot().thermalStatus)
            }
            return pcm
        }
    }

    private fun synthesizerFor(threads: Int): CandidateSynthesizer {
        val current = synthesizer
        if (current != null && synthesizerThreads == threads) return current
        if (current != null) {
            try {
                current.close()
            } catch (_: Throwable) {
                // The replacement session is what the next clause uses.
            }
        }
        return synthesizerFactory(threads).also {
            synthesizer = it
            synthesizerThreads = threads
        }
    }

    override fun close() {
        synchronized(lock) {
            synthesizer?.close()
            synthesizer = null
            synthesizerThreads = -1
        }
    }

    private fun modelReady(): Boolean = CandidateVoiceConfig.modelPresent(modelDir, config)

    fun interface SlowGenerateLogger {
        fun onSlow(elapsedMs: Long, thermalStatus: Int)

        companion object {
            fun androidLog(): SlowGenerateLogger = SlowGenerateLogger { elapsedMs, thermalStatus ->
                try {
                    android.util.Log.w(
                        TAG,
                        "JNI generate took ${elapsedMs}ms thermalStatus=$thermalStatus",
                    )
                } catch (_: Throwable) {
                    // android.util.Log is a stub on the JVM unit-test classpath.
                }
            }
        }
    }

    companion object {
        private const val TAG = "OwnerVoiceEngine"

        /** Log thermal status when one JNI generate exceeds this. The 15 s call timeout is unchanged. */
        const val SLOW_JNI_GENERATE_MS = 5_000L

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
            thermalPolicy: ThermalInferencePolicy = ThermalInferencePolicy(),
        ): OwnerVoiceEngine {
            val config = CandidateVoiceConfig.load(modelDir)
            val lexicon = TxtLexicon.load(lexiconFile.inputStream())
            val g2p = if (g2pFile != null && g2pFile.isFile) G2pEn(g2pFile, config.clusters) else null
            val frontend = LexiconG2pFrontend(lexicon, g2p, config.clusters, config.tokenCodepoints)
            val factory: (Int) -> CandidateSynthesizer = if (synthesizerFactory != null) {
                { _ -> synthesizerFactory() }
            } else {
                { threads -> SherpaCandidateSynthesizer(modelDir, config, numThreads = threads) }
            }
            return OwnerVoiceEngine(
                modelDir = modelDir,
                config = config,
                frontend = frontend,
                sherpaJni = sherpaJni,
                synthesizerFactory = factory,
                thermalPolicy = thermalPolicy,
            )
        }

        fun defaultModelDir(filesDir: File): File = File(filesDir, "voice/candidate")
        fun defaultLexiconAsset(): String = "voice/lexicon/lexicon.txt"
        fun defaultG2pAsset(): String = "voice/g2p/checkpoint20.npz"

        /**
         * Installs APK assets into [context].filesDir and loads the candidate engine.
         * Safe to call off the main thread (copies up to ~64 MB on first launch).
         * [thermalPolicy] is shared with the process thermal monitor; this method
         * does not register a listener and does not rebuild on thermal callbacks.
         */
        fun fromContext(
            context: Context,
            sherpaJni: SherpaJni = SherpaJni.system(),
            copyModel: Boolean = true,
            thermalPolicy: ThermalInferencePolicy = ThermalInferencePolicy(),
        ): OwnerVoiceEngine {
            val root = OwnerVoiceAssets.installRoot(context.filesDir)
            OwnerVoiceAssets.install(context.assets, root, copyModel = copyModel)
            return load(
                modelDir = File(root, "candidate"),
                lexiconFile = File(root, "lexicon/lexicon.txt"),
                g2pFile = File(root, "g2p/checkpoint20.npz"),
                sherpaJni = sherpaJni,
                thermalPolicy = thermalPolicy,
            )
        }

        fun deleteInstalled(filesDir: File): Boolean =
            OwnerVoiceAssets.deleteInstalledModel(OwnerVoiceAssets.installRoot(filesDir))
    }
}

/** Growable mono PCM buffer used to stitch clause audio. */
private class ShortArrayBuffer {
    private var data = ShortArray(0)
    var size: Int = 0
        private set

    fun append(samples: ShortArray) {
        if (samples.isEmpty()) return
        val need = size + samples.size
        if (need > data.size) {
            data = data.copyOf(maxOf(need, maxOf(16, data.size * 2)))
        }
        samples.copyInto(data, size)
        size = need
    }

    fun toShortArray(): ShortArray = if (size == data.size) data else data.copyOf(size)
}
