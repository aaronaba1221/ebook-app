// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.model.TextRange
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.AudioFocusGate
import app.ebook.tts.playback.PcmSink
import app.ebook.tts.playback.ReadAloudPlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class BookPlaybackTest {
    @Test fun pcmAudioIsWrittenToTheSinkInsteadOfBeingDropped() = runTest {
        val samples = shortArrayOf(11, 22, 33, 44)
        val sink = RecordingSink()
        val engine = PcmEngine(samples)
        ReadAloudPlaybackController(engine, sink, GrantFocus, backgroundScope).use { controller ->
            val started = BookPlayback.start(
                controller,
                BookPlayback.session("Harbor", ReadAloudVoiceKind.CLONED, listOf(SpeechRequest("u", "Hello."))),
            )
            runCurrent()
            assertTrue(started)
            assertEquals(samples.toList(), sink.played.toList())
            assertFalse(engine.audioDropped)
        }
    }

    @Test fun playScreenDoesNotDiscardAudioEvents() {
        val source = moduleFile("src/main/kotlin/app/ebook/feature/player/PlayerScreen.kt").readText()
        assertFalse(source.contains(".collect { }"))
        assertTrue(source.contains("playBook"))
        assertTrue(source.contains("ReadAloudExplainerHost"))
        assertFalse(source.contains("setEngineByPackageName"))
    }

    private class PcmEngine(private val samples: ShortArray) : SpeechEngine {
        var audioDropped = false
        override val id = "pcm"
        override val displayName = "pcm"
        override val isSyntheticVoice = true
        override val producesPcm = true
        override suspend fun isAvailable() = true
        override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
            emit(SpeechEvent.Started(request.utteranceId))
            emit(SpeechEvent.Audio(request.utteranceId, samples, 22_050))
            emit(SpeechEvent.Done(request.utteranceId))
        }
        override fun close() = Unit
    }

    private object GrantFocus : AudioFocusGate {
        override fun request() = true
        override fun abandon() = Unit
    }

    private class RecordingSink : PcmSink {
        private val samples = mutableListOf<Short>()
        val played: List<Short> get() = samples.toList()
        override var playheadFrame: Long = 0
        override var sampleRateHz: Int = 0
        override var isPlaying: Boolean = false
        override fun configure(sampleRateHz: Int) { this.sampleRateHz = sampleRateHz }
        override fun load(samples: ShortArray, startFrame: Long) {
            this.samples.clear()
            this.samples += samples.toList()
        }
        override fun append(samples: ShortArray) { this.samples += samples.toList() }
        override fun play() { isPlaying = true }
        override fun pause() { isPlaying = false }
        override fun flush() { samples.clear() }
        override fun seekToFrame(frame: Long) { playheadFrame = frame }
        override fun setListener(listener: PcmSink.Listener?) = Unit
        override fun close() = Unit
    }

    private fun moduleFile(relative: String): File {
        val candidates = listOf(File(relative), File("feature/player", relative))
        return candidates.firstOrNull { it.isFile } ?: error(relative)
    }
}
