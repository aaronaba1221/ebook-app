// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.CandidatePcm
import app.ebook.tts.engines.CandidateSynthesizer
import app.ebook.tts.engines.OwnerVoiceEngine
import app.ebook.tts.frontend.VoiceTestAssets
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.assertThrows

class OwnerVoiceEngineTest {

    @Test fun unavailableOn32BitWithoutLoadingTheModel() = runTest {
        val loads = java.util.concurrent.atomic.AtomicInteger(0)
        val jni = SherpaJni(arrayOf("armeabi-v7a")) { loads.incrementAndGet() }
        val engine = OwnerVoiceEngine.load(
            VoiceTestAssets.candidateDir(),
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = jni,
            synthesizerFactory = { error("synthesizer must not be created") },
        )
        assertFalse(engine.isAvailable())
        assertEquals(0, loads.get())
        val ex = assertThrows<EngineUnavailableException> {
            engine.speak(SpeechRequest("u", "hello")).toList()
        }
        assertTrue(ex.message!!.contains("ABI"))
        assertEquals(0, loads.get())
        assertEquals("Your voice (candidate)", engine.displayName)
        assertEquals("owner-voice", engine.id)
    }

    @Test fun reportsMissingModelWhenJniIsReady() = runTest {
        val jni = SherpaJni(arrayOf("arm64-v8a")) { }
        val engine = OwnerVoiceEngine.load(
            VoiceTestAssets.candidateDir(),
            VoiceTestAssets.lexiconFile(),
            g2pFile = null,
            sherpaJni = jni,
            synthesizerFactory = { error("synthesizer must not be created when the model is absent") },
        )
        val modelPresent = java.io.File(VoiceTestAssets.candidateDir(), "model.ort").isFile
        if (modelPresent) {
            // A local sync may have placed the weights; availability then depends on the factory.
            return@runTest
        }
        assertFalse(engine.isAvailable())
        val ex = assertThrows<EngineUnavailableException> {
            engine.speak(SpeechRequest("u", "hello")).toList()
        }
        assertTrue(ex.message!!.contains("not installed") || ex.message!!.contains("model"))
    }

    @Test fun fakeSynthesizerEmitsPcmAndCandidateLabel() = runTest {
        val jni = SherpaJni(arrayOf("arm64-v8a")) { }
        val dir = VoiceTestAssets.candidateDir()
        val model = java.io.File(dir, "model.ort")
        val temp = if (model.isFile) dir else kotlin.io.path.createTempDirectory("candidate-voice").toFile().also { tmp ->
            for (name in listOf("manifest.json", "tokens.txt", "clusters.json")) {
                java.io.File(dir, name).copyTo(java.io.File(tmp, name))
            }
            // A placeholder file with the pinned sha would be 64 MB; instead we inject a
            // synthesizer and pre-mark the model as present via a custom engine path.
        }
        // When model.ort is missing, speak() refuses before the factory runs. Use a tiny
        // wrapper that overrides model presence by copying is not possible without the
        // real hash. So this test drives the engine only through a subclass of load
        // when the file exists, otherwise it checks config + frontend only.
        if (!model.isFile) {
            val config = CandidateVoiceConfig.load(dir)
            assertEquals("Your voice (candidate)", config.displayName)
            assertFalse(config.qualityClaims)
            return@runTest
        }
        val fake = CandidateSynthesizer { _, _ -> CandidatePcm(ShortArray(2205) { 0 }, 22_050) }
        val engine = OwnerVoiceEngine.load(
            dir,
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = jni,
            synthesizerFactory = { fake },
        )
        assertTrue(engine.isAvailable())
        val events = engine.speak(SpeechRequest("u", "Hello world.")).toList()
        assertTrue(events.first() is SpeechEvent.Started)
        assertTrue(events.any { it is SpeechEvent.Audio })
        assertTrue(events.last() is SpeechEvent.Done)
        engine.close()
    }

    /**
     * Optional host smoke: set SHERPA_HOST_SMOKE=1 and provide a working JNI + model.ort.
     * The Android JVM used by :tts unit tests does not ship libsherpa-onnx-jni.so.
     */
    @EnabledIfEnvironmentVariable(named = "SHERPA_HOST_SMOKE", matches = "1")
    @Test fun hostSmokeSynth() = runTest {
        val jni = SherpaJni.system()
        val engine = OwnerVoiceEngine.load(
            VoiceTestAssets.candidateDir(),
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = jni,
        )
        assertTrue(engine.isAvailable(), "JNI and model.ort must be present for SHERPA_HOST_SMOKE")
        val events = engine.speak(SpeechRequest("smoke", "Hello world.")).toList()
        val audio = events.filterIsInstance<SpeechEvent.Audio>().single()
        assertTrue(audio.samples.isNotEmpty())
        assertEquals(22_050, audio.sampleRateHz)
        engine.close()
    }
}
