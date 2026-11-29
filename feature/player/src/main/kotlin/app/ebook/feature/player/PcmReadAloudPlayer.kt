// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.tts.WordHighlight
import app.ebook.tts.WordHighlightClock
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.SynthesizedSentence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * In-app player that consumes synthesised PCM, exposes pause / seek / skip-by-sentence, and
 * publishes a [WordHighlightClock] for the reader.
 *
 * Intended Media3 integration (DESIGN.md § player options): subclass
 * [androidx.media3.common.SimpleBasePlayer] (UnstableApi) and write PCM to an AudioTrack.
 * MediaSession in [ReadAloudPlaybackService] takes any [androidx.media3.common.Player].
 *
 * This interface is the stable app-facing contract so the rest of the app can compile without
 * Media3 on the classpath during prep.
 */
interface ReadAloudPlayer : WordHighlightClock, AutoCloseable {
    val isPlaying: StateFlow<Boolean>
    val currentSentenceIndex: StateFlow<Int>
    val playbackSpeed: StateFlow<Float>
    val playbackPitch: StateFlow<Float>

    fun load(sentences: List<QueuedSentence>)
    fun play()
    fun pause()
    /** Seek to the start of [index], cancelling prefetched audio after that point. */
    fun skipToSentence(index: Int)
    /** Seek to a frame within the current sentence. Highlighting jumps to wordAtFrame. */
    fun seekToFrame(frame: Long)
    /**
     * Apply speed / pitch to *subsequent* synthesis (engine-side, [app.ebook.tts.SpeechRequest]).
     * Live mid-utterance change via Media3 [androidx.media3.common.PlaybackParameters] is an
     * open question (DESIGN.md); the stub only stores the values.
     */
    fun setSpeed(speed: Float)
    fun setPitch(pitch: Float)
}

/** STUB. No audio, no Media3. */
class StubReadAloudPlayer : ReadAloudPlayer {
    override val isPlaying = MutableStateFlow(false)
    override val currentSentenceIndex = MutableStateFlow(0)
    override val playbackSpeed = MutableStateFlow(1.0f)
    override val playbackPitch = MutableStateFlow(1.0f)
    override val current: StateFlow<WordHighlight?> = MutableStateFlow(null)
    override val highlights: Flow<WordHighlight> = emptyFlow()

    override fun load(sentences: List<QueuedSentence>) = Unit
    override fun play() { isPlaying.value = true }
    override fun pause() { isPlaying.value = false }
    override fun skipToSentence(index: Int) { currentSentenceIndex.value = index }
    override fun seekToFrame(frame: Long) = Unit
    override fun setSpeed(speed: Float) { playbackSpeed.value = speed }
    override fun setPitch(pitch: Float) { playbackPitch.value = pitch }
    override fun close() {
        isPlaying.value = false
    }
}

/** Listener surface the full player will call when a prefetched sentence is ready to write. */
fun interface PreparedSentenceListener {
    fun onPrepared(item: SynthesizedSentence)
}
