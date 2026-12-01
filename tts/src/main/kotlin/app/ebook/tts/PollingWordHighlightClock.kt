// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Playhead sample consumed by [PollingWordHighlightClock]. [isPlaying] false freezes the last word. */
data class PlayheadSnapshot(
    val isPlaying: Boolean,
    val atFrame: Long,
    val sentenceIndex: Int,
    val utteranceId: String,
    val sampleRateHz: Int,
    val sentence: TextRange,
    val timing: WordTimingEstimator.TimingMap,
)

fun interface PlayheadSource {
    fun snapshot(): PlayheadSnapshot?
}

/**
 * Polls [PlayheadSource] every [pollInterval] (default 50 ms, DESIGN.md §9 / Q12) and emits a
 * [WordHighlight] only when the current word (utterance, sentence index, and range) changes.
 * The first sample is taken on construction so the opening word is not delayed by a tick. [refresh] also samples immediately so a seek does not wait for the next tick. While paused, the last
 * highlight is held and playhead movement is ignored. A null snapshot (stopped) clears [current].
 *
 * Tests should launch the clock on `backgroundScope` and use `advanceTimeBy` from
 * kotlinx-coroutines-test (already a `:tts` test dependency).
 */
class PollingWordHighlightClock(
    private val source: PlayheadSource,
    scope: CoroutineScope,
    private val pollInterval: Duration = DEFAULT_POLL_INTERVAL,
) : WordHighlightClock, AutoCloseable {

    private val _current = MutableStateFlow<WordHighlight?>(null)
    private val _highlights = MutableSharedFlow<WordHighlight>(extraBufferCapacity = 16)
    private var lastKey: WordKey? = null
    private var hasEmitted = false
    private val job: Job = scope.launch { loop() }

    init {
        // First highlight immediately, not after the first [pollInterval] tick (Jojo review).
        sample()
    }

    override val current: StateFlow<WordHighlight?> = _current.asStateFlow()
    override val highlights: Flow<WordHighlight> = _highlights.asSharedFlow()

    /**
     * Sample the playhead now (seek / skip). Emits only if the word changed.
     * [force] also emits while paused, so a seek can move the highlight before audio resumes.
     */
    fun refresh(force: Boolean = false) = sample(force)

    private suspend fun loop() {
        while (true) {
            delay(pollInterval) // cancelled with the clock's job
            sample(force = false)
        }
    }

    @Synchronized
    private fun sample(force: Boolean = false) {
        val snap = source.snapshot()
        if (snap == null) {
            _current.value = null
            lastKey = null
            hasEmitted = false
            return
        }
        if (!snap.isPlaying && !force) {
            // Freeze: do not follow a playhead that still advances under a pause flag.
            // A forced sample (seek / skip) still moves the word while paused.
            return
        }
        val word = snap.timing.wordAtFrame(snap.atFrame)
        val event = WordHighlight(
            utteranceId = snap.utteranceId,
            sentenceIndex = snap.sentenceIndex,
            sentence = snap.sentence,
            word = word?.range,
            atFrame = snap.atFrame,
            wordStartFrame = word?.startFrame ?: 0L,
            wordEndFrame = word?.endFrame ?: snap.timing.totalFrames,
            sampleRateHz = snap.sampleRateHz,
        )
        val key = WordKey(snap.utteranceId, snap.sentenceIndex, word?.range?.start, word?.range?.end)
        if (hasEmitted && key == lastKey) return
        hasEmitted = true
        lastKey = key
        _current.value = event
        _highlights.tryEmit(event)
    }

    override fun close() {
        job.cancel()
    }

    private data class WordKey(
        val utteranceId: String,
        val sentenceIndex: Int,
        val start: Int?,
        val end: Int?,
    )

    companion object {
        val DEFAULT_POLL_INTERVAL: Duration = 50.milliseconds
    }
}
