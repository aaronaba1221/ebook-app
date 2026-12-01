// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import app.ebook.tts.playback.AudioFocusGate
import app.ebook.tts.playback.PcmSink
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.ReadAloudPlaybackController
import app.ebook.tts.playback.ReadAloudSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReadAloudPlaybackControllerTest {

    private class FakeEngine(
        private val pcm: Map<String, ShortArray>,
        private val failIds: Set<String> = emptySet(),
    ) : SpeechEngine {
        override val id = "fake"
        override val displayName = "fake"
        override val isSyntheticVoice = true
        override val producesPcm = true
        override suspend fun isAvailable() = true
        override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
            emit(SpeechEvent.Started(request.utteranceId))
            if (request.utteranceId in failIds) {
                emit(SpeechEvent.Failed(request.utteranceId, "boom"))
                return@flow
            }
            emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        override fun close() = Unit
    }

    private class FakeFocus(var grant: Boolean = true) : AudioFocusGate {
        var requests = 0
        var abandons = 0
        override fun request(): Boolean { requests++; return grant }
        override fun abandon() { abandons++ }
    }

    private class FakeSink : PcmSink {
        override var playheadFrame: Long = 0L
            private set
        override var sampleRateHz: Int = 0
            private set
        override var isPlaying: Boolean = false
            private set
        var loaded: ShortArray = ShortArray(0)
            private set
        var loadStartFrame: Long = 0L
            private set
        private var listener: PcmSink.Listener? = null
        private val total: Long get() = loadStartFrame + loaded.size

        override fun configure(sampleRateHz: Int) { this.sampleRateHz = sampleRateHz }
        override fun load(samples: ShortArray, startFrame: Long) {
            loaded = samples.copyOf(); loadStartFrame = startFrame; playheadFrame = startFrame
        }
        override fun play() { isPlaying = true }
        override fun pause() { isPlaying = false }
        override fun flush() { loaded = ShortArray(0); loadStartFrame = 0; playheadFrame = 0; isPlaying = false }
        override fun seekToFrame(frame: Long) { playheadFrame = frame }
        override fun setListener(listener: PcmSink.Listener?) { this.listener = listener }
        override fun close() { flush(); listener = null }
        fun advanceTo(frame: Long) {
            playheadFrame = frame
            listener?.onPlayhead(frame, total, total > 0 && frame >= total)
        }
    }

    private fun sentence(index: Int, id: String, text: String) =
        QueuedSentence(index, SpeechRequest(id, text), TextRange(0, text.length), listOf(1))

    private fun session() = ReadAloudSession(
        bookTitle = "Test Book",
        chapterTitle = "Chapter 3",
        voiceKind = ReadAloudVoiceKind.CLONED,
        sentences = listOf(sentence(0, "a", "one"), sentence(1, "b", "two"), sentence(2, "c", "three")),
    )

    private val pcm = mapOf("a" to ShortArray(10), "b" to ShortArray(20), "c" to ShortArray(30))

    @Test fun playRequestsFocusAndFeedsTheCurrentSentenceToTheSink() = runTest {
        val sink = FakeSink(); val focus = FakeFocus()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, focus, backgroundScope).use { player ->
            player.load(session()); runCurrent()
            assertTrue(player.play()); runCurrent()
            assertEquals(1, focus.requests)
            assertTrue(player.isPlaying.value)
            assertEquals(0, player.currentSentenceIndex.value)
            assertEquals(10, sink.loaded.size)
            assertEquals(22_050, sink.sampleRateHz)
            assertEquals("AI voice · Chapter 3", player.mediaLabels.subtitle)
            assertEquals(0, player.current.value?.sentenceIndex)
        }
    }

    @Test fun skipNextAndPreviousMoveBySentence() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.skipToNext(); runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertEquals(20, sink.loaded.size)
            player.skipToPrevious(); runCurrent()
            assertEquals(0, player.currentSentenceIndex.value)
            assertEquals(10, sink.loaded.size)
        }
    }

    @Test fun endOfSentenceAdvancesToTheNext() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            sink.advanceTo(10); runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertEquals(20, sink.loaded.size)
        }
    }

    @Test fun transientFocusLossPausesWithoutDuckingAndResumesOnGain() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.onAudioFocusLoss(transient = true)
            assertFalse(player.isPlaying.value); assertFalse(sink.isPlaying)
            player.onAudioFocusGain(); runCurrent()
            assertTrue(player.isPlaying.value)
        }
    }

    @Test fun permanentFocusLossDoesNotAutoResume() = runTest {
        val sink = FakeSink(); val focus = FakeFocus()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, focus, backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.onAudioFocusLoss(transient = false)
            assertFalse(player.isPlaying.value); assertEquals(1, focus.abandons)
            player.onAudioFocusGain(); runCurrent()
            assertFalse(player.isPlaying.value)
        }
    }

    @Test fun becomingNoisyPausesAndDoesNotAutoResumeOnFocusGain() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.onAudioBecomingNoisy()
            assertFalse(player.isPlaying.value)
            player.onAudioFocusGain(); runCurrent()
            assertFalse(player.isPlaying.value)
        }
    }

    @Test fun deniedFocusDoesNotStartPlayback() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(mapOf("a" to ShortArray(10))), sink, FakeFocus(grant = false), backgroundScope).use { player ->
            player.load(ReadAloudSession("B", null, ReadAloudVoiceKind.SYSTEM, listOf(sentence(0, "a", "one"))))
            runCurrent()
            assertFalse(player.play())
            assertFalse(player.isPlaying.value)
            assertEquals("Device voice", player.mediaLabels.subtitle)
        }
    }

    @Test fun seekToFrameReloadsFromThatOffset() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.seekToFrame(4)
            assertEquals(4L, sink.loadStartFrame)
            assertEquals(6, sink.loaded.size)
            assertTrue(player.isPlaying.value)
        }
    }

    @Test fun thermalPrefetchOffSynthesizesOnlyTheCurrentSentenceUntilItEnds() = runTest {
        val started = mutableListOf<String>()
        val engine = recordingEngine(started)
        val sink = FakeSink()
        ReadAloudPlaybackController(
            engine,
            sink,
            FakeFocus(),
            backgroundScope,
            prefetchEnabled = { false },
        ).use { player ->
            player.load(session())
            runCurrent()
            assertEquals(listOf("a"), started)
            assertTrue(player.play())
            runCurrent()
            sink.advanceTo(10)
            runCurrent()
            assertEquals(listOf("a", "b"), started)
            assertEquals(1, player.currentSentenceIndex.value)
        }
    }

    @Test fun restoringPrefetchSynthesizesTheRestOfTheSession() = runTest {
        val started = mutableListOf<String>()
        var prefetch = false
        val engine = recordingEngine(started)
        ReadAloudPlaybackController(
            engine,
            FakeSink(),
            FakeFocus(),
            backgroundScope,
            prefetchEnabled = { prefetch },
        ).use { player ->
            player.load(session())
            runCurrent()
            assertEquals(listOf("a"), started)
            prefetch = true
            player.onPrefetchPolicyChanged()
            runCurrent()
            assertEquals(listOf("a", "b", "c"), started)
        }
    }

    private fun recordingEngine(started: MutableList<String>): SpeechEngine {
        val fake = FakeEngine(pcm)
        return object : SpeechEngine by fake {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                started += request.utteranceId
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
    }

    @Test fun stopAbandonsFocus() = runTest {
        val sink = FakeSink(); val focus = FakeFocus()
        ReadAloudPlaybackController(FakeEngine(mapOf("a" to ShortArray(10))), sink, focus, backgroundScope).use { player ->
            player.load(ReadAloudSession("B", "Ch", ReadAloudVoiceKind.KOKORO, listOf(sentence(0, "a", "one"))))
            runCurrent(); player.play(); runCurrent()
            player.stop()
            assertEquals(1, focus.abandons)
            assertFalse(player.isPlaying.value)
            assertEquals("AI voice · Ch", player.mediaLabels.subtitle)
        }
    }
}
