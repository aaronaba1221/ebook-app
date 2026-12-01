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
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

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

    @Test fun reportsMissingModelWhenJniIsReady(@TempDir tmp: File) = runTest {
        val dir = VoiceTestAssets.isolatedCandidateWithoutModel(File(tmp, "candidate"))
        assertFalse(File(dir, "model.ort").isFile)
        val jni = SherpaJni(arrayOf("arm64-v8a")) { }
        val engine = OwnerVoiceEngine.load(
            dir,
            VoiceTestAssets.lexiconFile(),
            g2pFile = null,
            sherpaJni = jni,
            synthesizerFactory = { error("synthesizer must not be created when the model is absent") },
        )
        assertFalse(engine.isAvailable())
        val ex = assertThrows<EngineUnavailableException> {
            engine.speak(SpeechRequest("u", "hello")).toList()
        }
        assertTrue(ex.message!!.contains("not installed") || ex.message!!.contains("model"))
    }

    @Test fun fakeSynthesizerEmitsPcmAndCandidateLabel(@TempDir tmp: File) = runTest {
        val dir = VoiceTestAssets.isolatedCandidateWithModel(File(tmp, "candidate"))
        val jni = SherpaJni(arrayOf("arm64-v8a")) { }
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

    @Test fun longSentenceGeneratesOncePerClauseAndKeepsSentenceOffsets(@TempDir tmp: File) = runTest {
        val dir = VoiceTestAssets.isolatedCandidateWithModel(File(tmp, "candidate"))
        val batches = mutableListOf<Int>()
        val fake = CandidateSynthesizer { phonemes, _ ->
            batches += phonemes.size
            CandidatePcm(ShortArray(50), 22_050)
        }
        val engine = OwnerVoiceEngine.load(
            dir,
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = SherpaJni(arrayOf("arm64-v8a")) { },
            synthesizerFactory = { fake },
        )
        val sentence = List(8) { "one two three four five" }.joinToString(", ")
        val events = engine.speak(SpeechRequest("u", sentence)).toList()
        assertTrue(batches.size > 1, "expected one generate per clause, calls=$batches")
        assertTrue(batches.all { it == 1 }, "each generateWithConfig is one clause: $batches")
        val audio = events.filterIsInstance<SpeechEvent.Audio>().single()
        assertEquals(batches.size * 50, audio.samples.size)
        val words = events.filterIsInstance<SpeechEvent.WordRange>()
        assertEquals(0, words.first().range.start)
        assertTrue(words.any { (it.atFrame ?: 0L) >= 50L })
        assertTrue(words.all { it.range.end <= sentence.length })
        engine.close()
    }

    @Test fun twoShortSentencesStaySeparateGeneratesWithUtteranceOffsets(@TempDir tmp: File) = runTest {
        val dir = VoiceTestAssets.isolatedCandidateWithModel(File(tmp, "candidate"))
        val calls = AtomicInteger(0)
        val fake = CandidateSynthesizer { phonemes, _ ->
            calls.incrementAndGet()
            assertEquals(1, phonemes.size)
            CandidatePcm(ShortArray(10), 22_050)
        }
        val engine = OwnerVoiceEngine.load(
            dir,
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = SherpaJni(arrayOf("arm64-v8a")) { },
            synthesizerFactory = { fake },
        )
        val text = "Hello world. Hello world."
        val events = engine.speak(SpeechRequest("u", text)).toList()
        assertEquals(2, calls.get())
        val words = events.filterIsInstance<SpeechEvent.WordRange>()
        assertEquals(0, words.first().range.start)
        val secondHello = words.first { it.range.start > 0 && text.substring(it.range.start, it.range.end).startsWith("Hello") }
        assertTrue(secondHello.range.start > "Hello world.".length)
        assertTrue((secondHello.atFrame ?: 0L) >= 10L)
        engine.close()
    }

    @Test fun thermalThreadChangeRebuildsTheSynthesizerOnlyWhenApplied(@TempDir tmp: File) = runTest {
        val dir = VoiceTestAssets.isolatedCandidateWithModel(File(tmp, "candidate"))
        val policy = ThermalInferencePolicy()
        val creates = AtomicInteger(0)
        val fake = CandidateSynthesizer { _, _ -> CandidatePcm(ShortArray(8), 22_050) }
        val engine = OwnerVoiceEngine.load(
            dir,
            VoiceTestAssets.lexiconFile(),
            VoiceTestAssets.g2pFile(),
            sherpaJni = SherpaJni(arrayOf("arm64-v8a")) { },
            synthesizerFactory = {
                creates.incrementAndGet()
                fake
            },
            thermalPolicy = policy,
        )
        val live = AtomicInteger(ThermalInferencePolicy.STATUS_NONE)
        policy.currentStatus = { live.get() }
        suspend fun speak() {
            engine.speak(SpeechRequest("u", "Hello world.")).toList()
        }
        speak()
        assertEquals(1, creates.get())
        assertTrue(policy.onListenerStatus(ThermalInferencePolicy.STATUS_MODERATE))
        assertEquals(1, policy.snapshot().numThreads)
        assertEquals(1, creates.get())
        live.set(ThermalInferencePolicy.STATUS_MODERATE)
        speak()
        assertEquals(2, creates.get())
        assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertEquals(1, policy.snapshot().numThreads)
        assertEquals(2, creates.get())
        // Re-read is still hot, so the LIGHT listener is not confirmed and the
        // session built for 1 thread is kept.
        speak()
        assertEquals(1, policy.snapshot().numThreads)
        assertEquals(2, creates.get())
        assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        live.set(ThermalInferencePolicy.STATUS_LIGHT)
        speak()
        assertEquals(2, policy.snapshot().numThreads)
        assertTrue(policy.snapshot().prefetchEnabled)
        assertEquals(3, creates.get())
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
