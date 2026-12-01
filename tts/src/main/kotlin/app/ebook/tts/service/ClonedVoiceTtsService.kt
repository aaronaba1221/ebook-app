// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.DeviceThermalMonitor
import app.ebook.tts.OnDevicePcmEngine
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.SpeechEngine
import app.ebook.tts.ThermalInferencePolicy
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import app.ebook.tts.engines.OwnerVoiceEngine
import app.ebook.tts.engines.TimedSpeechEngine
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * System TTS engine so other apps can speak with the owner's cloned voice after
 * Aaron's 2026-11-30 decision. In-app read-aloud does **not** go through this
 * service; it uses [app.ebook.tts.SpeechEngine] plus the Media3
 * [app.ebook.feature.player.ReadAloudPlaybackService] path.
 *
 * Required overrides are those listed by
 * [TextToSpeechService](https://developer.android.com/reference/android/speech/tts/TextToSpeechService):
 * [onIsLanguageAvailable], [onLoadLanguage], [onGetLanguage], [onSynthesizeText], [onStop].
 *
 * Contract (same documentation page, plus
 * [SynthesisCallback](https://developer.android.com/reference/android/speech/tts/SynthesisCallback)):
 * - [onSynthesizeText] runs on a single synthesis thread, not the main thread, and must be
 *   synchronous: do not retain [callback] or call it after this method returns.
 * - Stream PCM with [SynthesisCallback.start], [SynthesisCallback.audioAvailable], then
 *   [SynthesisCallback.done]. Call [SynthesisCallback.done] even after [SynthesisCallback.error].
 * - Call [SynthesisCallback.rangeStart] with phoneme-weighted frame markers so clients receive
 *   [android.speech.tts.UtteranceProgressListener.onRangeStart] (API 26+, our minSdk).
 *
 * The bundled voice is English (United States) only. If the voice is turned off or
 * deleted in Settings, the model is missing, or owner-voice init throws, language
 * queries return [TextToSpeech.LANG_MISSING_DATA] and [onSynthesizeText] rejects
 * with an error — it does not crash, and it does not fall back to another engine
 * (the in-app player is what falls back to system TTS).
 *
 * No quality claims. The voice remains a candidate until the S22 bench and a
 * listening pass are done.
 */
class ClonedVoiceTtsService : TextToSpeechService() {

    @Volatile private var stopRequested = false
    @Volatile private var voiceState = BundledVoiceState()
    @Volatile private var stateLoaded = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineLock = Any()
    private var cachedEngine: SpeechEngine? = null
    private val thermalPolicy = ThermalInferencePolicy()
    private var thermalMonitor: DeviceThermalMonitor? = null

    override fun onCreate() {
        super.onCreate()
        // Updates [thermalPolicy] only. [OwnerVoiceEngine] applies a thread change on the
        // next clause and does not rebuild from this callback. No prefetch queue here.
        thermalMonitor = DeviceThermalMonitor(this, thermalPolicy)
        scope.launch {
            try {
                applicationContext.let { ctx ->
                    val prefs = ctx.bundledVoicePreferences()
                    prefs.state.collect { next ->
                        val previous = voiceState
                        voiceState = next
                        stateLoaded = true
                        if (previous.useBundled && !next.useBundled) {
                            releaseEngine()
                        }
                    }
                }
            } catch (_: Throwable) {
                // Leave [voiceState] at its last known value; synthesis still gates on the model.
            }
        }
    }

    override fun onDestroy() {
        thermalMonitor?.close()
        thermalMonitor = null
        scope.cancel()
        releaseEngine()
        super.onDestroy()
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        return ClonedVoiceTtsSupport.languageAvailability(lang, country, variant, isVoiceUsable())
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetLanguage(): Array<String> = ClonedVoiceTtsLanguage.defaultLanguage

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val result = onIsLanguageAvailable(lang, country, variant)
        return if (result >= TextToSpeech.LANG_AVAILABLE) ClonedVoiceTtsLanguage.VOICE_NAME else null
    }

    override fun onIsValidVoiceName(voiceName: String?): Int {
        if (!ClonedVoiceTtsLanguage.isKnownVoiceName(voiceName)) {
            return TextToSpeech.LANG_NOT_SUPPORTED
        }
        return if (isVoiceUsable()) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_MISSING_DATA
    }

    override fun onLoadVoice(voiceName: String?): Int {
        if (!ClonedVoiceTtsLanguage.isKnownVoiceName(voiceName)) {
            return TextToSpeech.LANG_NOT_SUPPORTED
        }
        return if (isVoiceUsable()) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_MISSING_DATA
    }

    override fun onGetVoices(): MutableList<Voice> {
        if (!isVoiceUsable()) return mutableListOf()
        return mutableListOf(
            Voice(
                ClonedVoiceTtsLanguage.VOICE_NAME,
                Locale.US,
                Voice.QUALITY_NORMAL,
                Voice.LATENCY_NORMAL,
                /* requiresNetworkConnection = */ false,
                emptySet(),
            ),
        )
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (callback == null) return
        stopRequested = false
        try {
            synthesizeOrReject(request, callback)
        } catch (t: Throwable) {
            rejectSafely(callback, TextToSpeech.ERROR_SYNTHESIS)
        }
    }

    override fun onStop() {
        stopRequested = true
    }

    private fun synthesizeOrReject(request: SynthesisRequest?, callback: SynthesisCallback) {
        if (stopRequested) return
        if (request == null) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_INVALID_REQUEST)
            return
        }
        val lang = request.language
        val country = request.country
        val variant = request.variant
        val languageResult = onIsLanguageAvailable(lang, country, variant)
        if (languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_INVALID_REQUEST)
            return
        }
        if (languageResult == TextToSpeech.LANG_MISSING_DATA || !isVoiceUsable()) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_NOT_INSTALLED_YET)
            return
        }
        val text = request.charSequenceText?.toString() ?: ""
        if (text.isBlank()) {
            val rate = sampleRateHz()
            callback.start(rate, android.media.AudioFormat.ENCODING_PCM_16BIT, ClonedVoiceTtsPcm.CHANNELS)
            callback.done()
            return
        }
        val engine = try {
            engineOrNull()
        } catch (_: Throwable) {
            null
        }
        if (engine == null) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        val speechRequest = SpeechRequest(
            utteranceId = "system-tts",
            text = text,
            locale = localeOf(lang, country, variant),
            // SynthesisRequest.getSpeechRate() is an int, 100 = 1x.
            speed = (request.speechRate / 100f).coerceIn(0.1f, 6.0f),
        )
        val events = try {
            runBlocking { engine.speak(speechRequest).toList() }
        } catch (_: Throwable) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        if (stopRequested) {
            if (callback.hasStarted() && !callback.hasFinished()) callback.done()
            return
        }
        val failed = events.filterIsInstance<SpeechEvent.Failed>().firstOrNull()
        if (failed != null) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        val audio = events.filterIsInstance<SpeechEvent.Audio>().firstOrNull()
        if (audio == null) {
            ClonedVoiceTtsRejection.reject(callback, TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        val words = events.filterIsInstance<SpeechEvent.WordRange>().map { event ->
            WordTimingEstimator.TimedWord(
                range = event.range,
                startFrame = event.atFrame ?: 0L,
                endFrame = event.atFrame ?: 0L,
                phonemeCount = 1,
            )
        }
        ClonedVoiceTtsPcm.stream(
            callback = callback,
            samples = audio.samples,
            sampleRateHz = audio.sampleRateHz,
            words = words,
            shouldStop = { stopRequested },
        )
    }

    private fun isVoiceUsable(): Boolean {
        val state = currentState()
        return try {
            ClonedVoiceTtsSupport.isUsable(this, state)
        } catch (_: Throwable) {
            false
        }
    }

    private fun currentState(): BundledVoiceState {
        if (stateLoaded) return voiceState
        val snapshot = try {
            ClonedVoiceTtsSupport.readStateBlocking(this)
        } catch (_: Throwable) {
            voiceState
        }
        voiceState = snapshot
        stateLoaded = true
        return snapshot
    }

    private fun engineOrNull(): SpeechEngine? {
        synchronized(engineLock) {
            if (!isVoiceUsable()) {
                releaseEngineLocked()
                return null
            }
            cachedEngine?.let { return it }
            val copyModel = currentState().copyModel
            val created = TimedSpeechEngine(
                factory = {
                    OwnerVoiceEngine.fromContext(
                        context = this@ClonedVoiceTtsService,
                        copyModel = copyModel,
                        thermalPolicy = thermalPolicy,
                    )
                },
            )
            cachedEngine = created
            return created
        }
    }

    private fun releaseEngine() {
        synchronized(engineLock) { releaseEngineLocked() }
    }

    private fun releaseEngineLocked() {
        val old = cachedEngine
        cachedEngine = null
        if (old != null) {
            try {
                old.close()
            } catch (_: Throwable) {
                // Best-effort.
            }
        }
    }

    private fun sampleRateHz(): Int {
        synchronized(engineLock) {
            val engine = cachedEngine
            if (engine is OnDevicePcmEngine) return engine.sampleRateHz
        }
        return 22_050
    }

    private fun localeOf(lang: String?, country: String?, variant: String?): Locale {
        if (lang.isNullOrBlank()) return Locale.US
        return try {
            Locale.Builder()
                .setLanguage(if (ClonedVoiceTtsLanguage.isEnglish(lang)) "en" else lang)
                .setRegion(
                    when {
                        country.isNullOrBlank() || ClonedVoiceTtsLanguage.isUnitedStates(country) -> "US"
                        else -> country
                    },
                )
                .setVariant(variant.orEmpty())
                .build()
        } catch (_: Throwable) {
            Locale.US
        }
    }

    private fun rejectSafely(callback: SynthesisCallback, code: Int) {
        try {
            if (callback.hasFinished()) return
            if (callback.hasStarted()) {
                callback.error(code)
                callback.done()
            } else {
                ClonedVoiceTtsRejection.reject(callback, code)
            }
        } catch (_: Throwable) {
            // The synthesis thread must still return.
        }
    }
}
