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
import app.ebook.tts.playback.readAloudLog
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
 * Each clause is emitted as soon as that call returns: word ranges for the
 * clause, then that clause's PCM. Ranges use the parent sentence
 * (`clause.start` plus the word's offset in the clause, plus the sentence's
 * offset in the request so they stay offsets into [SpeechRequest.text]).
 * `atFrame` is the sample count of earlier clauses in that sentence only.
 * Later clauses do not rewrite frames already emitted. [ClauseAudioStitcher]
 * is applied to the clause just generated.
 *
 * Inference threads follow [thermalPolicy]. A MODERATE-or-hotter listener
 * event throttles to 1 thread immediately; the native session is rebuilt on
 * the next clause, not from the callback. LIGHT or NONE only arms a restore.
 * Each clause re-reads the live thermal status and restores 2 threads only
 * when that read is still cool. Each `generateWithConfig` is one
 * [ClauseNativeRunner] call so [TimedSpeechEngine] can bound it by 15 s.
 * This class logs a generate that exceeds 5 s and does not raise that timeout.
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
    private val initialSynthesizer: CandidateSynthesizer? = null,
) : OnDevicePcmEngine, ClauseNativeCalls {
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

    init {
        val ready = initialSynthesizer
        if (ready != null) {
            synthesizer = ready
            synthesizerThreads = thermalPolicy.snapshot().numThreads
        }
    }

    @Volatile private var nativeCalls: ClauseNativeRunner = ClauseNativeRunner.Inline

    override fun bindNativeCalls(runner: ClauseNativeRunner) {
        nativeCalls = runner
    }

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
        var started = false
        var anyAudio = false
        for (span in spans) {
            val sentence = request.text.substring(span.start, span.end)
            val preview = frontend.phonemizeSpan(sentence)
            if (preview.codepoints.isEmpty()) continue
            val phonemeCount = preview.wordPhones.sumOf { WordTimingEstimator.phonemeTokenCount(it) }
            val clauses = ClauseSplitter.splitLeading(
                sentence = sentence,
                lengthScale = config.lengthScale,
                speed = request.speed,
                phonemeCount = phonemeCount,
            )
            var sentenceFrames = 0L
            for (clause in clauses) {
                val phones = if (clauses.size == 1 && clause.text == sentence) {
                    preview
                } else {
                    frontend.phonemizeSpan(clause.text)
                }
                if (phones.codepoints.isEmpty()) continue
                val generated = generateClause(phones.codepoints, request.speed)
                if (generated.samples.isEmpty()) continue
                val counts = phones.wordPhones.map { WordTimingEstimator.phonemeTokenCount(it) }
                // One clause only. Earlier clauses were already emitted; passing
                // them again would recompute frames that listeners already have.
                val stitched = ClauseAudioStitcher.stitch(
                    sentence = sentence,
                    parts = listOf(ClauseAudioStitcher.Part(clause, generated.samples, counts)),
                    sampleRateHz = generated.sampleRateHz,
                    utteranceId = request.utteranceId,
                )
                if (!started) {
                    emit(SpeechEvent.Started(request.utteranceId))
                    started = true
                }
                for (word in stitched.timing.words) {
                    emit(
                        SpeechEvent.WordRange(
                            request.utteranceId,
                            TextRange(span.start + word.range.start, span.start + word.range.end),
                            sentenceFrames + word.startFrame,
                        ),
                    )
                }
                emit(
                    SpeechEvent.Audio(
                        request.utteranceId,
                        generated.samples.copyOf(),
                        generated.sampleRateHz,
                    ),
                )
                sentenceFrames += generated.samples.size.toLong()
                anyAudio = true
            }
        }
        if (!anyAudio) {
            emit(SpeechEvent.Failed(request.utteranceId, "No pronounceable text"))
            return@flow
        }
        emit(SpeechEvent.Done(request.utteranceId))
    }

    /**
     * One `generateWithConfig` for this clause. Re-reads the live thermal status
     * here (the confirming sample for a pending restore) and replaces the native
     * session only when the applied thread count changed. The thermal callback
     * itself does not rebuild.
     */
    private suspend fun generateClause(codepoints: IntArray, speed: Float): CandidatePcm {
        var regimeChanged = false
        val pcm = nativeCalls.call {
            synchronized(lock) {
                regimeChanged = thermalPolicy.sampleAtClause()
                val snapshot = thermalPolicy.snapshot()
                val synth = synthesizerFor(snapshot.numThreads)
                readAloudLog("generateClause threads=${snapshot.numThreads} chars=${codepoints.size}")
                val start = nanoTime()
                val generated = synth.synthesize(arrayOf(codepoints), speed)
                val elapsedMs = (nanoTime() - start) / 1_000_000L
                if (elapsedMs > SLOW_JNI_GENERATE_MS) {
                    slowGenerateLogger.onSlow(elapsedMs, thermalPolicy.snapshot().thermalStatus)
                }
                generated
            }
        }
        if (regimeChanged) thermalPolicy.dispatchAppliedChange()
        return pcm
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

    /**
     * Builds the native session before the first timed clause. Model load is
     * not counted against the 15 s generate budget.
     */
    fun warm() {
        if (!modelReady()) return
        try {
            val synth = synthesizerFor(thermalPolicy.snapshot().numThreads)
            val phones = frontend.phonemize("a").firstOrNull { it.isNotEmpty() } ?: return
            val started = System.nanoTime()
            synth.synthesize(arrayOf(phones), 1f)
            readAloudLog("warm generate ${(System.nanoTime() - started) / 1_000_000}ms")
        } catch (_: Throwable) {
            // JNI or the model file is not ready. The first clause reports that.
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

        /** Log thermal status when one JNI generate exceeds this. The 15 s per-call timeout is unchanged. */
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
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                // Lexicon parse overlaps the model session. A test factory is not
                // called here: those tests require the synthesizer to stay unbuilt.
                val lexiconFuture = pool.submit<TxtLexicon> {
                    lexiconFile.inputStream().use { TxtLexicon.load(it) }
                }
                val synthFuture = if (
                    synthesizerFactory == null &&
                    CandidateVoiceConfig.modelPresent(modelDir, config)
                ) {
                    pool.submit<CandidateSynthesizer> {
                        SherpaCandidateSynthesizer(
                            modelDir,
                            config,
                            numThreads = thermalPolicy.snapshot().numThreads,
                        )
                    }
                } else {
                    null
                }
                val g2p = if (g2pFile != null && g2pFile.isFile) G2pEn(g2pFile, config.clusters) else null
                val lexicon = lexiconFuture.get()
                val prebuilt = try {
                    synthFuture?.get()
                } catch (_: Exception) {
                    null
                }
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
                    initialSynthesizer = prebuilt,
                )
            } finally {
                pool.shutdown()
            }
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
            val started = System.nanoTime()
            OwnerVoiceAssets.install(context.assets, root, copyModel = copyModel)
            val engine = load(
                modelDir = File(root, "candidate"),
                lexiconFile = File(root, "lexicon/lexicon.txt"),
                g2pFile = File(root, "g2p/checkpoint20.npz"),
                sherpaJni = sherpaJni,
                thermalPolicy = thermalPolicy,
            )
            engine.warm()
            try {
                android.util.Log.i(TAG, "engine build ${(System.nanoTime() - started) / 1_000_000}ms")
            } catch (_: Throwable) {
            }
            return engine
        }

        fun deleteInstalled(filesDir: File): Boolean =
            OwnerVoiceAssets.deleteInstalledModel(OwnerVoiceAssets.installRoot(filesDir))
    }
}
