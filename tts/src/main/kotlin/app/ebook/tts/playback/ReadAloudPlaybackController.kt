// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.tts.PlayheadSnapshot
import app.ebook.tts.PlayheadSource
import app.ebook.tts.PollingWordHighlightClock
import app.ebook.tts.ReadAloudMediaCopy
import app.ebook.tts.ReadAloudMediaLabels
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechEngine
import app.ebook.tts.WordHighlight
import app.ebook.tts.WordHighlightClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Book / chapter / voice identity applied to a list of sentences. */
data class ReadAloudSession(
    val bookTitle: String,
    val chapterTitle: String? = null,
    val voiceKind: ReadAloudVoiceKind,
    val sentences: List<QueuedSentence>,
)

enum class ReadAloudPauseReason {
    USER,
    AUDIO_FOCUS,
    BECOMING_NOISY,
}

/**
 * Pure-Kotlin playback state machine: look-ahead synthesis, sentence skip, playhead, audio-focus
 * policy, and becoming-noisy pause. A [PcmSink] is the only audio output (AudioTrack in the
 * service, a fake in unit tests). No Android or Media3 types, so this is JVM-testable.
 *
 * [LookaheadSynthesisQueue] delivers each clause as [SynthesisQueueEvent.Chunk] and the
 * finished sentence as [SynthesisQueueEvent.Ready]. The first clause of the current
 * sentence starts the sink. Later clauses of that sentence are appended. Sentence
 * index stays the seek and highlight unit. The playhead reaching the end of audio
 * written so far does not skip to the next sentence until that sentence's speak has
 * finished. Mid-sentence seek stays inside audio already produced.
 *
 * Queue events are applied on [playbackDispatcher], which the service sets to the
 * playback looper. Player commands run on that same looper, so a clause cannot
 * append after the current sentence has moved on. Tests pass an explicit
 * dispatcher; the default runs the apply inline.
 */
class ReadAloudPlaybackController(
    private val engine: SpeechEngine,
    private val sink: PcmSink,
    private val focus: AudioFocusGate,
    private val scope: CoroutineScope,
    private val lookahead: Int = 1,
    private val prefetchEnabled: () -> Boolean = { true },
    private val playbackDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) : PlayheadSource, WordHighlightClock, AutoCloseable {

    private val queue = LookaheadSynthesisQueue(engine, lookahead, prefetchEnabled)

    private val _isPlaying = MutableStateFlow(false)
    private val _currentSentenceIndex = MutableStateFlow(0)
    private val _hasAudioFocus = MutableStateFlow(false)
    private val _isEnded = MutableStateFlow(false)

    // [snapshot] reads this map, so it must exist before the clock's immediate first sample.
    private val prepared = ConcurrentHashMap<Int, SynthesizedSentence>()
    private val sentenceFinished = ConcurrentHashMap.newKeySet<Int>()
    private var pendingSeekFrame: Long? = null

    // After the StateFlows and [prepared]: the clock samples immediately and calls [snapshot].
    private val clock = PollingWordHighlightClock(this, scope)

    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    val currentSentenceIndex: StateFlow<Int> = _currentSentenceIndex.asStateFlow()
    val hasAudioFocus: StateFlow<Boolean> = _hasAudioFocus.asStateFlow()
    val isEnded: StateFlow<Boolean> = _isEnded.asStateFlow()

    override val current: StateFlow<WordHighlight?> = clock.current
    override val highlights = clock.highlights

    var session: ReadAloudSession? = null
        private set

    val mediaLabels: ReadAloudMediaLabels
        get() {
            val current = session
            return if (current == null) {
                ReadAloudMediaCopy.labels(ReadAloudVoiceKind.CLONED, null)
            } else {
                ReadAloudMediaCopy.labels(current.voiceKind, current.chapterTitle)
            }
        }

    private var collectJob: Job? = null
    private var playWhenReady = false
    private var pausedForTransientFocus = false
    private var pauseReason: ReadAloudPauseReason? = null

    init {
        sink.setListener { _, _, ended ->
            val index = _currentSentenceIndex.value
            if (ended && playWhenReady && sentenceFinished.contains(index)) {
                skipToSentence(index + 1, fromPlayheadEnd = true)
            } else if (playWhenReady) {
                clock.refresh()
            }
        }
    }

    fun load(session: ReadAloudSession) {
        queue.cancelFrom(Int.MIN_VALUE)
        prepared.clear()
        sentenceFinished.clear()
        pendingSeekFrame = null
        sink.flush()
        this.session = session
        playWhenReady = false
        pausedForTransientFocus = false
        pauseReason = null
        _isPlaying.value = false
        _isEnded.value = false
        val start = session.sentences.minOfOrNull { it.index } ?: 0
        _currentSentenceIndex.value = start
        startCollectionFrom(start)
        clock.refresh()
    }

    /**
     * Requests audio focus and starts (or resumes) the current sentence. Returns false if focus
     * was denied.
     */
    fun play(): Boolean {
        if (session == null) return false
        _isEnded.value = false
        if (!_hasAudioFocus.value) {
            if (!focus.request()) return false
            _hasAudioFocus.value = true
        }
        playWhenReady = true
        pausedForTransientFocus = false
        pauseReason = null
        val preparedCurrent = prepared[_currentSentenceIndex.value]
        if (preparedCurrent != null) {
            startCurrent(preparedCurrent)
        }
        return true
    }

    fun pause(reason: ReadAloudPauseReason = ReadAloudPauseReason.USER) {
        playWhenReady = false
        pauseReason = reason
        sink.pause()
        _isPlaying.value = false
        clock.refresh()
    }

    fun stop() {
        playWhenReady = false
        pausedForTransientFocus = false
        pauseReason = null
        stopCollection()
        sink.pause()
        sink.flush()
        _isPlaying.value = false
        if (_hasAudioFocus.value) {
            focus.abandon()
            _hasAudioFocus.value = false
        }
        clock.refresh()
    }

    fun skipToNext() = skipToSentence(_currentSentenceIndex.value + 1)

    fun skipToPrevious() = skipToSentence(_currentSentenceIndex.value - 1)

    fun skipToSentence(index: Int, fromPlayheadEnd: Boolean = false) {
        val sentences = session?.sentences ?: return
        if (sentences.isEmpty()) return
        val min = sentences.minOf { it.index }
        val max = sentences.maxOf { it.index }
        if (index > max) {
            playWhenReady = false
            _isEnded.value = true
            sink.pause()
            _isPlaying.value = false
            clock.refresh()
            return
        }
        _isEnded.value = false
        pendingSeekFrame = null
        val clamped = index.coerceAtLeast(min)
        if (!fromPlayheadEnd && clamped == _currentSentenceIndex.value && prepared[clamped] != null) {
            return
        }
        _currentSentenceIndex.value = clamped
        val keepFrom = clamped + lookahead + 1
        queue.cancelFrom(keepFrom)
        prepared.keys.filter { it >= keepFrom }.forEach { prepared.remove(it) }
        val item = prepared[clamped]
        val stillArriving = item != null &&
            !sentenceFinished.contains(clamped) &&
            collectJob?.isActive == true
        if (item != null && (sentenceFinished.contains(clamped) || stillArriving)) {
            if (playWhenReady) startCurrent(item) else {
                sink.pause()
                loadIntoSink(item, startFrame = 0L)
                clock.refresh()
            }
        } else {
            if (item != null) prepared.remove(clamped)
            sink.pause()
            sink.flush()
            _isPlaying.value = false
            startCollectionFrom(clamped)
            clock.refresh()
        }
    }

    fun seekToFrame(frame: Long) {
        val item = prepared[_currentSentenceIndex.value] ?: return
        val known = item.pcm.size.toLong()
        if (frame > known) {
            // The clause that contains this frame has not been generated yet.
            pendingSeekFrame = frame
            return
        }
        pendingSeekFrame = null
        val clamped = frame.coerceIn(0L, known)
        loadIntoSink(item, startFrame = clamped)
        if (playWhenReady) {
            sink.play()
            _isPlaying.value = true
        }
        clock.refresh()
    }

    /** Permanent or transient loss, including LOSS_TRANSIENT_CAN_DUCK — we pause, never duck. */
    fun onAudioFocusLoss(transient: Boolean) {
        if (transient) {
            val wasPlaying = playWhenReady
            pause(ReadAloudPauseReason.AUDIO_FOCUS)
            pausedForTransientFocus = wasPlaying
        } else {
            pausedForTransientFocus = false
            pause(ReadAloudPauseReason.AUDIO_FOCUS)
            if (_hasAudioFocus.value) {
                focus.abandon()
                _hasAudioFocus.value = false
            }
        }
    }

    /** Resume only if we paused for a transient loss (DESIGN.md §6). Permanent loss waits for the user. */
    fun onAudioFocusGain() {
        _hasAudioFocus.value = true
        if (pausedForTransientFocus) {
            play()
        }
    }

    fun onAudioBecomingNoisy() {
        pausedForTransientFocus = false
        pause(ReadAloudPauseReason.BECOMING_NOISY)
    }

    /**
     * Thermal prefetch changed. Does not rebuild the speech engine.
     * While prefetch is off, synthesis of later sentences is cancelled and only the
     * current sentence is queued. Restoring prefetch continues from the next sentence.
     */
    fun onPrefetchPolicyChanged() {
        queue.notifyPrefetchChanged()
        if (session == null) return
        if (!prefetchEnabled()) {
            queue.cancelFrom(_currentSentenceIndex.value + 1)
            return
        }
        val current = _currentSentenceIndex.value
        val start = when {
            prepared[current] == null && collectJob?.isActive != true -> current
            else -> current + 1
        }
        startCollectionFrom(start)
    }

    override fun snapshot(): PlayheadSnapshot? {
        val item = prepared[_currentSentenceIndex.value] ?: return null
        return PlayheadSnapshot(
            isPlaying = _isPlaying.value,
            atFrame = sink.playheadFrame.coerceAtMost(item.pcm.size.toLong()),
            sentenceIndex = item.sentence.index,
            utteranceId = item.sentence.request.utteranceId,
            sampleRateHz = item.sampleRateHz,
            sentence = item.sentence.sourceRange,
            timing = item.timing,
        )
    }

    override fun close() {
        stop()
        clock.close()
        sink.close()
        prepared.clear()
        session = null
    }

    /**
     * First clause of the current sentence starts playback. Later clauses append.
     * A sentence that is not current is only retained for seek and for when we
     * land on it.
     */
    private fun acceptSentenceAudio(item: SynthesizedSentence, complete: Boolean) {
        val index = item.sentence.index
        val previous = prepared[index]
        prepared[index] = item
        if (complete) sentenceFinished.add(index)
        if (index != _currentSentenceIndex.value) return
        if (previous == null) {
            if (playWhenReady) {
                startCurrent(item)
            } else {
                sink.pause()
                loadIntoSink(item, startFrame = 0L)
                clock.refresh()
            }
        } else if (item.pcm.size > previous.pcm.size) {
            sink.append(item.pcm.copyOfRange(previous.pcm.size, item.pcm.size))
            if (playWhenReady && !sink.isPlaying) {
                sink.play()
                _isPlaying.value = true
            }
            clock.refresh()
        } else {
            clock.refresh()
        }
        val pending = pendingSeekFrame
        if (pending != null && pending <= item.pcm.size.toLong()) {
            seekToFrame(pending)
        }
    }

    private fun startCurrent(item: SynthesizedSentence) {
        loadIntoSink(item, startFrame = 0L)
        sink.play()
        _isPlaying.value = true
        clock.refresh()
    }

    private fun loadIntoSink(item: SynthesizedSentence, startFrame: Long) {
        sink.configure(item.sampleRateHz)
        val start = startFrame.coerceIn(0L, item.pcm.size.toLong()).toInt()
        val remaining = if (start >= item.pcm.size) ShortArray(0) else item.pcm.copyOfRange(start, item.pcm.size)
        sink.load(remaining, startFrame = start.toLong())
    }

    private fun startCollectionFrom(startIndex: Int) {
        val sentences = session?.sentences ?: return
        // A cancelled prefetch can leave a partial buffer that is not finished.
        // Keeping that key would skip the sentence forever and stall at its end.
        val pending = sentences.filter { it.index >= startIndex && !sentenceFinished.contains(it.index) }
        for (sentence in pending) prepared.remove(sentence.index)
        queue.cancelFrom(startIndex)
        val previous = collectJob
        collectJob = scope.launch {
            previous?.join()
            val toEnqueue = if (prefetchEnabled()) pending else pending.take(1)
            if (toEnqueue.isEmpty()) return@launch
            try {
                queue.enqueue(toEnqueue).collect { event ->
                    withContext(playbackDispatcher) {
                        when (event) {
                            is SynthesisQueueEvent.Chunk -> acceptSentenceAudio(event.item, complete = false)
                            is SynthesisQueueEvent.Ready -> acceptSentenceAudio(event.item, complete = true)
                            is SynthesisQueueEvent.Failed -> {
                                sentenceFinished.add(event.index)
                                if (event.index == _currentSentenceIndex.value && playWhenReady) {
                                    skipToSentence(event.index + 1)
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Expected on seek / close.
            }
        }
    }

    private fun stopCollection() {
        queue.cancelFrom(Int.MIN_VALUE)
        collectJob?.cancel()
        collectJob = null
    }
}
