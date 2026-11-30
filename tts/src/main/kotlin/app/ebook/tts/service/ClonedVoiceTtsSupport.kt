// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.speech.tts.TextToSpeech
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.CandidateVoiceConfig
import app.ebook.tts.SherpaJni
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.engines.OwnerVoiceAssets
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Availability gate shared by [ClonedVoiceTtsService], `CHECK_TTS_DATA`, and
 * `GET_SAMPLE_TEXT`. The engine is usable only when the bundled voice is enabled
 * and not deleted in Settings, the model is present (installed or still in the
 * APK), and sherpa-onnx JNI can load.
 *
 * When the voice is turned off or deleted, language queries return
 * [TextToSpeech.LANG_MISSING_DATA] and synthesis is rejected with
 * [TextToSpeech.ERROR_NOT_INSTALLED_YET]. That is not a quality claim.
 */
object ClonedVoiceTtsSupport {

    fun isUsable(
        state: BundledVoiceState,
        modelPresent: Boolean,
        sherpaReady: Boolean,
    ): Boolean = state.useBundled && modelPresent && sherpaReady

    fun isUsable(context: Context, state: BundledVoiceState, sherpa: SherpaJni = SherpaJni.system()): Boolean =
        isUsable(state, modelPresent(context, state), sherpa.isAvailable())

    /**
     * True when a model can be loaded without violating a delete. A deleted voice
     * stays unavailable even if `model.ort` is still in the APK. An enabled voice
     * that has not been copied to filesDir yet is available if the asset is present.
     */
    fun modelPresent(context: Context, state: BundledVoiceState): Boolean {
        if (state.deleted) return false
        if (installedModelPresent(context.filesDir)) return true
        return assetExists(context.assets, "voice/candidate/model.ort")
    }

    fun installedModelPresent(filesDir: File): Boolean {
        val dir = File(OwnerVoiceAssets.installRoot(filesDir), "candidate")
        val config = try {
            CandidateVoiceConfig.load(dir)
        } catch (_: Exception) {
            return false
        }
        return CandidateVoiceConfig.modelPresent(dir, config)
    }

    fun assetExists(assets: AssetManager, path: String): Boolean {
        return try {
            assets.open(path).use { true }
        } catch (_: Exception) {
            false
        }
    }

    fun languageAvailability(
        lang: String?,
        country: String?,
        variant: String?,
        usable: Boolean,
    ): Int = ClonedVoiceTtsLanguage.availability(lang, country, variant, usable)

    data class VoiceData(
        val resultCode: Int,
        val available: ArrayList<String>,
        val unavailable: ArrayList<String>,
    ) {
        fun toIntent(): Intent {
            return Intent()
                .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, available)
                .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, unavailable)
        }
    }

    fun voiceData(usable: Boolean): VoiceData {
        val name = ClonedVoiceTtsLanguage.CHECK_VOICE_NAME
        return if (usable) {
            VoiceData(
                resultCode = TextToSpeech.Engine.CHECK_VOICE_DATA_PASS,
                available = arrayListOf(name),
                unavailable = arrayListOf(),
            )
        } else {
            VoiceData(
                resultCode = TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL,
                available = arrayListOf(),
                unavailable = arrayListOf(name),
            )
        }
    }

    fun voiceData(context: Context, state: BundledVoiceState, sherpa: SherpaJni = SherpaJni.system()): VoiceData =
        voiceData(isUsable(context, state, sherpa))

    /**
     * Snapshot of [app.ebook.tts.BundledVoicePreferences.state]. Returns [fallback]
     * if the store cannot be read in [timeoutMs] milliseconds.
     */
    fun readStateBlocking(
        context: Context,
        timeoutMs: Long = 1_000,
        fallback: BundledVoiceState = BundledVoiceState(),
    ): BundledVoiceState {
        return try {
            runBlocking {
                withTimeout(timeoutMs) {
                    context.bundledVoicePreferences().state.first()
                }
            }
        } catch (_: Throwable) {
            fallback
        }
    }
}
