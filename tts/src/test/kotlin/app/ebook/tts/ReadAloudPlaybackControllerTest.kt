// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import app.ebook.tts.playback.AudioFocusGate
import app.ebook.tts.playback.PcmSink
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.ReadAloudPlaybackController
import app.ebook.tts.playback.ReadAloudSession
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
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

        override fun retainedFrames(): Long = loaded.size.toLong()
        override fun configure(sampleRateHz: Int) { this.sampleRateHz = sampleRateHz }
        override fun load(samples: ShortArray, startFrame: Long) {
            loaded = samples.copyOf(); loadStartFrame = startFrame; playheadFrame = startFrame
        }
        override fun play() { isPlaying = true }
        var pauseCalls = 0
            private set
        var flushCalls = 0
            private set
        val appends = mutableListOf<ShortArray>()
        override fun append(samples: ShortArray) {
            if (samples.isEmpty()) return
            appends += samples.copyOf()
            val grown = ShortArray(loaded.size + samples.size)
            loaded.copyInto(grown)
            samples.copyInto(grown, loaded.size)
            loaded = grown
        }
        var onPause: () -> Unit = {}
        override fun pause() {
            pauseCalls++
            isPlaying = false
            onPause()
        }
        override fun flush() {
            flushCalls++
            loaded = ShortArray(0)
            loadStartFrame = 0
            playheadFrame = 0
            isPlaying = false
        }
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

    @Test fun playProducesAudioFramesAndAdvancesToTheNextSentence() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent()
            assertTrue(player.play()); runCurrent()
            assertTrue(sink.loaded.isNotEmpty(), "play must write PCM frames")
            assertTrue(player.isPlaying.value)
            assertEquals(0, player.currentSentenceIndex.value)
            sink.advanceTo(10)
            runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertTrue(sink.loaded.isNotEmpty(), "the next sentence must have frames")
        }
    }

    @Test fun aPauseThatReportsThePlayheadDoesNotReenterSkip() = runTest {
        val sink = FakeSink()
        var pauseCallbacks = 0
        sink.onPause = {
            val n = ++pauseCallbacks
            if (n > 4) error("skip re-entered from the sink callback")
            sink.advanceTo(sink.playheadFrame + sink.loaded.size.coerceAtLeast(1))
        }
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope, lookahead = 0).use { player ->
            player.load(session()); runCurrent()
            assertTrue(player.play()); runCurrent()
            assertTrue(sink.loaded.isNotEmpty())
            sink.advanceTo(sink.loaded.size.toLong())
            runCurrent()
            assertTrue(pauseCallbacks <= 4)
            assertTrue(player.currentSentenceIndex.value in 0..2)
        }
    }

    @Test fun playRequestsFocusAndFeedsTheCurrentSentenceToTheSink() = runTest {
        val sink = FakeSink(); val focus = FakeFocus()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, focus, backgroundScope).use { player ->
            player.load(session()); runCurrent()
            assertTrue(player.play()); runCurrent()
            assertEquals(1, focus.requests)
            assertTrue(player.isPlaying.value)
            assertEquals(0, player.currentSentenceIndex.value)
            assertEquals(30, sink.loaded.size)
            assertEquals(22_050, sink.sampleRateHz)
            assertEquals("Narrator (AI cloned voice) · Chapter 3", player.mediaLabels.subtitle)
            assertEquals(0, player.current.value?.sentenceIndex)
        }
    }

    @Test fun skipNextAndPreviousMoveBySentence() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            player.skipToNext(); runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertEquals(50, sink.loaded.size)
            player.skipToPrevious(); runCurrent()
            assertEquals(0, player.currentSentenceIndex.value)
            assertEquals(30, sink.loaded.size)
        }
    }

    @Test fun endOfSentenceAdvancesToTheNext() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session()); runCurrent(); player.play(); runCurrent()
            sink.advanceTo(10); runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertEquals(60, sink.loaded.size)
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
            assertTrue(sink.loaded.size >= 6)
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

    @Test fun firstClausePlaysBeforeTheRestAndAppendDoesNotFlush() = runTest {
        val releaseSecond = kotlinx.coroutines.CompletableDeferred<Unit>()
        val pcm = mapOf("a" to ShortArray(10), "b" to ShortArray(20), "c" to ShortArray(30))
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "a") {
                    emit(SpeechEvent.WordRange(request.utteranceId, TextRange(0, 3), 0L))
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10) { 1 }, 22_050))
                    releaseSecond.await()
                    emit(SpeechEvent.WordRange(request.utteranceId, TextRange(4, 7), 10L))
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(6) { 2 }, 22_050))
                } else {
                    emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
                }
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session())
            runCurrent()
            assertEquals(10, sink.loaded.size)
            assertEquals(0, player.currentSentenceIndex.value)
            assertTrue(player.play())
            runCurrent()
            assertTrue(player.isPlaying.value)
            val flushAfterPlay = sink.flushCalls
            val pauseAfterPlay = sink.pauseCalls
            sink.advanceTo(10)
            runCurrent()
            assertEquals(0, player.currentSentenceIndex.value)
            releaseSecond.complete(Unit)
            runCurrent()
            assertTrue(sink.loaded.size >= 16)
            assertEquals(flushAfterPlay, sink.flushCalls)
            assertEquals(pauseAfterPlay, sink.pauseCalls)
            assertEquals(0, player.currentSentenceIndex.value)
            val firstWord = player.snapshot()?.timing?.words?.firstOrNull()
            assertEquals(0L, firstWord?.startFrame)
            assertEquals(10L, player.snapshot()?.timing?.words?.getOrNull(1)?.startFrame)
            sink.advanceTo(16)
            runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
        }
    }

    @Test fun seekPastKnownAudioWaitsUntilThatClauseExists() = runTest {
        val releaseSecond = kotlinx.coroutines.CompletableDeferred<Unit>()
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10) { 1 }, 22_050))
                if (request.utteranceId == "a") {
                    releaseSecond.await()
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(40) { 2 }, 22_050))
                }
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session())
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            player.seekToFrame(30)
            assertEquals(0L, sink.loadStartFrame)
            assertEquals(10, sink.loaded.size)
            assertTrue(player.isPlaying.value)
            releaseSecond.complete(Unit)
            runCurrent()
            assertEquals(30L, sink.loadStartFrame)
            assertTrue(sink.loaded.size >= 20)
        }
    }

    @Test fun chunkForSentenceNDoesNotAppendAfterTheIndexMovesOn() = runTest {
        val releaseSecond = kotlinx.coroutines.CompletableDeferred<Unit>()
        val playback = GateDispatcher()
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "a") {
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10) { 1 }, 22_050))
                    releaseSecond.await()
                    emit(SpeechEvent.Audio(request.utteranceId, ShortArray(6) { 2 }, 22_050))
                } else {
                    emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
                }
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(
            engine,
            sink,
            FakeFocus(),
            backgroundScope,
            playbackDispatcher = playback,
        ).use { player ->
            player.load(session())
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            assertEquals(10, sink.loaded.size)
            playback.open = false
            releaseSecond.complete(Unit)
            runCurrent()
            val appendsBeforeSkip = sink.appends.size
            player.skipToSentence(1)
            runCurrent()
            playback.open = true
            playback.drain()
            runCurrent()
            assertEquals(1, player.currentSentenceIndex.value)
            assertTrue(
                sink.appends.drop(appendsBeforeSkip).none { appended ->
                    appended.size == 6 && appended.all { it.toInt() == 2 }
                },
                "late clause was appended after the sentence index moved: ${sink.appends}",
            )
        }
    }

    @Test fun unfinishedPrefetchIsSynthesizedAgainInsteadOfStalling() = runTest {
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val bSpeaks = AtomicInteger(0)
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                if (request.utteranceId == "b") {
                    val n = bSpeaks.incrementAndGet()
                    if (n == 1) {
                        emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4) { 3 }, 22_050))
                        release.await()
                        emit(SpeechEvent.Audio(request.utteranceId, ShortArray(6) { 3 }, 22_050))
                    } else {
                        emit(SpeechEvent.Audio(request.utteranceId, ShortArray(10) { 4 }, 22_050))
                    }
                } else {
                    emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
                }
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        var prefetch = true
        val sink = FakeSink()
        ReadAloudPlaybackController(
            engine,
            sink,
            FakeFocus(),
            backgroundScope,
            prefetchEnabled = { prefetch },
        ).use { player ->
            player.load(session())
            runCurrent()
            assertEquals(1, bSpeaks.get())
            prefetch = false
            player.onPrefetchPolicyChanged()
            release.complete(Unit)
            runCurrent()
            prefetch = true
            player.onPrefetchPolicyChanged()
            runCurrent()
            assertTrue(bSpeaks.get() >= 2, "speaks=${bSpeaks.get()}")
            player.skipToSentence(1)
            runCurrent()
            assertTrue(sink.loaded.size >= 10)
            assertEquals(1, player.currentSentenceIndex.value)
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
            assertEquals("Narrator (AI cloned voice) · Ch", player.mediaLabels.subtitle)
        }
    }

    @Test fun speedResynthesizesAndDoesNotStretchTheSink() = runTest {
        val seen = mutableListOf<Float>()
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                seen += request.speed
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(0), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session())
            runCurrent()
            player.play()
            runCurrent()
            assertEquals(listOf(1f), seen.distinct())
            player.setPlaybackSpeed(1.5f)
            runCurrent()
            assertEquals(1.5f, player.playbackSpeed.value)
            assertTrue(seen.contains(1.5f))
            assertEquals(1f, app.ebook.tts.playback.PlaybackRate.TRACK)
        }
    }

    @Test fun seekToWordSnapsWhitespaceAndHighlightsWhilePaused() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session())
            runCurrent()
            player.pause()
            player.seekToWord(0, 1)
            runCurrent()
            assertEquals(0, player.current.value?.sentenceIndex)
            assertEquals(0, player.current.value?.word?.start)
        }
    }

    @Test fun selfPlayingEngineDoesNotWritePcmOrOverlapUtterances() = runTest {
        var inSpeak = 0
        var maxInSpeak = 0
        val engine = object : SpeechEngine {
            override val id = "system"
            override val displayName = "Device voice"
            override val isSyntheticVoice = false
            override val producesPcm = false
            override suspend fun isAvailable() = true
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                inSpeak++
                maxInSpeak = maxOf(maxInSpeak, inSpeak)
                try {
                    emit(SpeechEvent.Started(request.utteranceId))
                    emit(SpeechEvent.WordRange(request.utteranceId, TextRange(0, 3)))
                    emit(SpeechEvent.Done(request.utteranceId))
                } finally {
                    inSpeak--
                }
            }
            override fun close() = Unit
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope).use { player ->
            player.load(session())
            runCurrent()
            assertEquals(0, sink.loaded.size)
            assertTrue(player.play())
            runCurrent()
            assertEquals(1, maxInSpeak)
            assertEquals(0, sink.loaded.size)
            assertTrue(player.current.value?.word != null || player.currentSentenceIndex.value >= 0)
        }
    }

    @Test fun deviceVoicePauseStopsAndResumeSpeaksTheRemainder() = runTest {
        val spoken = mutableListOf<String>()
        val engine = object : SpeechEngine {
            override val id = "system"
            override val displayName = "Device voice"
            override val isSyntheticVoice = false
            override val producesPcm = false
            override suspend fun isAvailable() = true
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                spoken += request.text
                emit(SpeechEvent.Started(request.utteranceId))
                val start = if (request.text.startsWith("Hello")) 6 else 0
                val end = (start + 5).coerceAtMost(request.text.length)
                emit(SpeechEvent.WordRange(request.utteranceId, TextRange(start, end)))
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { }
            }
            override fun close() = Unit
        }
        val session = ReadAloudSession(
            bookTitle = "Test Book",
            voiceKind = ReadAloudVoiceKind.SYSTEM,
            sentences = listOf(sentence(0, "a", "Hello world")),
        )
        ReadAloudPlaybackController(engine, FakeSink(), FakeFocus(), backgroundScope).use { player ->
            player.load(session)
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            assertEquals(listOf("Hello world"), spoken)
            player.pause()
            runCurrent()
            assertFalse(player.isPlaying.value)
            assertTrue(player.play())
            runCurrent()
            assertEquals(listOf("Hello world", "world"), spoken)
        }
    }

    @Test fun naturalEndDoesNotRestartThePrefetchedSentence() = runTest {
        val started = mutableListOf<String>()
        val holdNext = kotlinx.coroutines.CompletableDeferred<Unit>()
        val engine = object : SpeechEngine {
            override val id = "e"
            override val displayName = "e"
            override val isSyntheticVoice = true
            override val producesPcm = true
            override suspend fun isAvailable() = true
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                started += request.utteranceId
                emit(SpeechEvent.Started(request.utteranceId))
                emit(SpeechEvent.Audio(request.utteranceId, ShortArray(4), 22_050))
                if (request.utteranceId == "b") holdNext.await()
                emit(SpeechEvent.Done(request.utteranceId))
            }
            override fun close() = Unit
        }
        val sink = FakeSink()
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(session())
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            assertTrue(started.contains("b"), started.toString())
            sink.advanceTo(4)
            runCurrent()
            assertEquals(1, started.count { it == "b" })
            holdNext.complete(Unit)
        }
    }

    @Test fun rapidSkipsAndPlayPauseStayInsideTheChapter() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(session()); runCurrent(); assertTrue(player.play()); runCurrent()
            repeat(200) { step ->
                if (step % 2 == 0) player.skipToNext() else player.skipToPrevious()
                if (step % 11 == 0) {
                    player.pause()
                    player.play()
                }
                runCurrent()
            }
            repeat(6) { player.skipToNext(); runCurrent() }
            assertTrue(player.currentSentenceIndex.value in 0..2)
            assertTrue(player.isEnded.value || player.currentSentenceIndex.value == 2)
        }
    }

    @Test fun rapidPlaySeekSkipAndTapKeepTheLastPosition() = runTest {
        val sink = FakeSink()
        val engine = object : SpeechEngine by FakeEngine(pcm) {
            override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Started(request.utteranceId))
                kotlinx.coroutines.delay(30)
                emit(SpeechEvent.Audio(request.utteranceId, pcm[request.utteranceId] ?: ShortArray(4), 22_050))
                emit(SpeechEvent.Done(request.utteranceId))
            }
        }
        ReadAloudPlaybackController(engine, sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(session())
            runCurrent()
            repeat(50) { step ->
                when (step % 5) {
                    0 -> player.play()
                    1 -> player.pause()
                    2 -> player.seekTo(app.ebook.core.model.SeekTo(step % 3, spokenOffset = 0))
                    3 -> player.skipToNext()
                    else -> player.seekToWord(step % 3, 0)
                }
            }
            player.seekTo(app.ebook.core.model.SeekTo(2, spokenOffset = 0))
            player.play()
            advanceUntilIdle()
            assertEquals(2, player.currentSentenceIndex.value)
            assertFalse(player.isEnded.value)
        }
    }

    @Test fun controlsOtherThanPauseLeavePlaybackRunning() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(session())
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            assertTrue(player.isPlaying.value)
            player.skipToNext()
            runCurrent()
            assertTrue(player.isPlaying.value, "next sentence")
            player.skipToPrevious()
            runCurrent()
            assertTrue(player.isPlaying.value, "previous sentence")
            player.setPlaybackSpeed(1.25f)
            runCurrent()
            assertTrue(player.isPlaying.value, "speed")
            player.seekToWord(1, 1)
            runCurrent()
            assertTrue(player.isPlaying.value, "seek")
            player.pause()
            runCurrent()
            assertFalse(player.isPlaying.value, "pause")
        }
    }

    @Test fun previousWhilePlayingStaysPlaying() = runTest {
        val sink = FakeSink()
        ReadAloudPlaybackController(FakeEngine(pcm), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(session())
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            player.skipToNext()
            runCurrent()
            repeat(20) {
                player.skipToPrevious()
                runCurrent()
                assertTrue(player.isPlaying.value, "previous $it")
                player.skipToNext()
                runCurrent()
                assertTrue(player.isPlaying.value, "next $it")
            }
        }
    }

    @Test fun aReadySentenceStartsAtTheTappedWord() = runTest {
        val text = "alpha bravo charlie delta echo foxtrot golf hotel"
        val sink = FakeSink()
        val chapter = ReadAloudSession(
            bookTitle = "Book",
            chapterTitle = "Chapter",
            voiceKind = ReadAloudVoiceKind.CLONED,
            sentences = listOf(
                sentence(0, "a", "Opening sentence stays put."),
                sentence(1, "b", text),
            ),
        )
        val audio = mapOf("a" to ShortArray(40), "b" to ShortArray(1000))
        ReadAloudPlaybackController(FakeEngine(audio), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(chapter)
            runCurrent()
            player.seekToWord(1, text.indexOf("delta"))
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            assertTrue(player.isPlaying.value)
            assertEquals(1, player.currentSentenceIndex.value)
            assertTrue(sink.loadStartFrame > 0L, "frame=${sink.loadStartFrame}")
        }
    }

    @Test fun playbackContinuesPastNineSentencesWithoutRestartingAtTheOpening() = runTest {
        val count = 12
        val sentences = (0 until count).map { index ->
            sentence(index, "s$index", "Sentence $index is spoken here.")
        }
        val audio = sentences.associate { it.request.utteranceId to ShortArray(8) }
        val sink = FakeSink()
        val chapter = ReadAloudSession(
            bookTitle = "Book",
            chapterTitle = "Chapter",
            voiceKind = ReadAloudVoiceKind.CLONED,
            sentences = sentences,
        )
        ReadAloudPlaybackController(FakeEngine(audio), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(chapter)
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            var steps = 0
            while (!player.isEnded.value && steps < 40) {
                val before = player.currentSentenceIndex.value
                sink.advanceTo((sink.playheadFrame + sink.loaded.size).coerceAtLeast(sink.playheadFrame + 1))
                runCurrent()
                steps++
                if (player.currentSentenceIndex.value == 0 && before > 0) {
                    error("playback restarted at the opening after sentence $before")
                }
            }
            assertTrue(player.isEnded.value, "index=${player.currentSentenceIndex.value} steps=$steps")
            assertEquals(count - 1, player.currentSentenceIndex.value)
        }
    }

    @Test fun aTrailingRunOfStarsStopsInsteadOfFlippingTheLastTwoItems() = runTest {
        val spoken = (0..4).map { index -> sentence(index, "s$index", "Sentence $index is spoken here.") }
        val stars = sentence(5, "stars", "*******")
        val sentences = spoken + stars
        val audio = spoken.associate { it.request.utteranceId to ShortArray(8) } + ("stars" to ShortArray(0))
        val sink = FakeSink()
        val chapter = ReadAloudSession(
            bookTitle = "Book",
            chapterTitle = "Chapter One",
            voiceKind = ReadAloudVoiceKind.CLONED,
            sentences = sentences,
        )
        ReadAloudPlaybackController(FakeEngine(audio), sink, FakeFocus(), backgroundScope, lookahead = 1).use { player ->
            player.load(chapter)
            runCurrent()
            assertTrue(player.play())
            runCurrent()
            var steps = 0
            var flips = 0
            var previous = player.currentSentenceIndex.value
            while (!player.isEnded.value && steps < 24) {
                val end = (sink.loadStartFrame + sink.loaded.size).coerceAtLeast(sink.playheadFrame + 1)
                sink.advanceTo(end)
                runCurrent()
                val index = player.currentSentenceIndex.value
                if (index != previous) flips++
                previous = index
                steps++
            }
            assertTrue(player.isEnded.value, "index=${player.currentSentenceIndex.value} steps=$steps")
            assertFalse(player.isPlaying.value)
            assertTrue(flips < 12, "item id flipped $flips times")
            assertTrue(player.currentSentenceIndex.value <= 5)
        }
    }

    @Test fun theSameTransitionStopsAfterAHandfulOfRepeats() {
        val guard = app.ebook.tts.playback.AdvanceGuard(limit = 4)
        assertFalse(guard.repeated(4, 5))
        assertFalse(guard.repeated(4, 5))
        assertFalse(guard.repeated(4, 5))
        assertTrue(guard.repeated(4, 5))
        guard.reset()
        assertFalse(guard.repeated(4, 5))
    }
}

/** Queues playback applies until [open] is set, so a skip can land before a clause. */
private class GateDispatcher : CoroutineDispatcher() {
    var open = true
    private val waiting = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (open) block.run() else waiting.addLast(block)
    }

    fun drain() {
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
    }
}
