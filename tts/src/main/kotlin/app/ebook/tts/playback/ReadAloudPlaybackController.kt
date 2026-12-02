// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.TextRange
import app.ebook.tts.PlayheadSnapshot
import app.ebook.tts.PlayheadSource
import app.ebook.tts.PollingWordHighlightClock
import app.ebook.tts.ReadAloudMediaCopy
import app.ebook.tts.ReadAloudMediaLabels
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechEngine
import app.ebook.tts.WordHighlight
import app.ebook.tts.WordHighlightClock
import app.ebook.tts.WordTimingEstimator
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
    val bookId: String? = null,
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

    private var speedFactor = PlaybackRate.TRACK
    private val _playbackSpeed = MutableStateFlow(PlaybackRate.TRACK)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    /** Character offset a self-playing engine should speak from. 0 speaks the whole sentence. */
    private var resumeCharOffset = 0
    private var armedSentence: Int? = null
    private var armedChar: Int = 0

    private val queue = LookaheadSynthesisQueue(
        engine,
        lookahead,
        prefetchEnabled,
        playbackSpeed = { speedFactor },
        speakFromChar = { resumeCharOffset },
    )

    private val _isPlaying = MutableStateFlow(false)
    private val _currentSentenceIndex = MutableStateFlow(0)
    private val _hasAudioFocus = MutableStateFlow(false)
    private val _isEnded = MutableStateFlow(false)

    // [snapshot] reads this map, so it must exist before the clock's immediate first sample.
    private val prepared = ConcurrentHashMap<Int, SynthesizedSentence>()
    private val sentenceFinished = ConcurrentHashMap.newKeySet<Int>()
    private var pendingSeekFrame: Long? = null
    private var pendingWord: PendingWordSeek? = null
    private var pinned: PlayheadSnapshot? = null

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

    /**
     * Next [load] starts at [sentenceIndex], and a self-playing engine speaks from [charOffset]
     * instead of the start of that sentence. Call it on the same thread as [load].
     */
    fun armWord(sentenceIndex: Int, charOffset: Int) {
        armedSentence = sentenceIndex
        armedChar = charOffset.coerceAtLeast(0)
    }

    fun load(session: ReadAloudSession) {
        val armed = armedSentence
        val armedAt = armedChar
        armedSentence = null
        queue.cancelFrom(Int.MIN_VALUE)
        prepared.clear()
        sentenceFinished.clear()
        pendingSeekFrame = null
        sink.pause()
        sink.flush()
        this.session = session
        playWhenReady = false
        pausedForTransientFocus = false
        pauseReason = null
        _isPlaying.value = false
        _isEnded.value = false
        val startSentence = armed?.let { index -> session.sentences.firstOrNull { it.index == index } }
            ?: session.sentences.minByOrNull { it.index }
        val offset = if (armed != null && startSentence != null) {
            WordTimingEstimator.wordStartAt(startSentence.request.text, armedAt)
        } else {
            0
        }
        resumeCharOffset = offset
        pendingWord = if (armed != null && startSentence != null) PendingWordSeek(startSentence.index, offset) else null
        _currentSentenceIndex.value = startSentence?.index ?: 0
        if (startSentence != null && offset > 0) pinWord(startSentence, offset)
        startCollectionFrom(startSentence?.index ?: 0)
        clock.refresh(force = offset > 0)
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
        if (!engine.producesPcm) {
            _isPlaying.value = true
            if (collectJob?.isActive != true) startCollectionFrom(_currentSentenceIndex.value)
            clock.refresh(force = true)
            return true
        }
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
        // TextToSpeech has no pause. Cancelling speak() calls stop(), which cuts the
        // utterance off now. [resumeCharOffset] keeps the last reported word so Resume
        // speaks the remainder instead of the whole sentence. If the engine has not
        // reported a range yet, the offset stays 0 and the sentence starts again.
        if (!engine.producesPcm) stopCollection()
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
        resumeCharOffset = 0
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
        if (pendingWord?.sentenceIndex != index.coerceAtLeast(min)) pendingWord = null
        val clamped = index.coerceAtLeast(min)
        if (!fromPlayheadEnd && clamped == _currentSentenceIndex.value && prepared[clamped] != null) {
            return
        }
        _currentSentenceIndex.value = clamped
        val item = prepared[clamped]
        val stillArriving = item != null &&
            !sentenceFinished.contains(clamped) &&
            collectJob?.isActive == true
        if (item != null && (sentenceFinished.contains(clamped) || stillArriving)) {
            // Drop sentences the old producer would still synthesise before [clamped].
            queue.cancelFrom(clamped + lookahead + 1)
            prepared.keys.filter { it < clamped }.forEach { prepared.remove(it) }
            if (playWhenReady) startCurrent(item) else {
                sink.pause()
                loadIntoSink(item, startFrame = 0L)
                clock.refresh(force = true)
            }
        } else if (fromPlayheadEnd && collectJob?.isActive == true) {
            // N+1 is already in the producer. Cancelling it here drops that work
            // and the native call still holds the engine lock, so the replacement
            // waits behind the call we just abandoned.
            readAloudLog("natural end keep in-flight index=$clamped")
            clock.refresh(force = true)
        } else {
            // A finished sentence whose audio was discarded (skip back) has to be
            // synthesised again. Leaving it in sentenceFinished makes the collector
            // skip it and the sink stay empty.
            sentenceFinished.remove(clamped)
            prepared.remove(clamped)
            prepared.keys.filter { it < clamped }.forEach { prepared.remove(it) }
            sink.pause()
            sink.flush()
            _isPlaying.value = false
            // Abort the in-flight producer. cancelFrom(target + lookahead) still
            // synthesises every sentence before the target, and the next collector
            // waits on that job. A natural end must not cancel the speak() that
            // just finished, or awaitClose stops the next utterance.
            if (fromPlayheadEnd) {
                readAloudLog("natural end resynthesize index=$clamped")
                scope.launch { startCollectionFrom(clamped, abortInFlight = false) }
            } else {
                startCollectionFrom(clamped, abortInFlight = true)
            }
            clock.refresh(force = true)
        }
    }

    /**
     * Move playback to the word at [charOffset] in sentence [sentenceIndex]
     * (offset into that sentence's [SpeechRequest.text]). Whitespace snaps to the
     * next word. The highlight updates immediately, including while paused.
     */
    fun seekToWord(sentenceIndex: Int, charOffset: Int) {
        val sentences = session?.sentences ?: return
        val target = sentences.firstOrNull { it.index == sentenceIndex } ?: return
        val offset = WordTimingEstimator.wordStartAt(target.request.text, charOffset)
        if (!engine.producesPcm) {
            seekSelfPlaying(target, offset)
            return
        }
        pendingSeekFrame = null
        pendingWord = PendingWordSeek(sentenceIndex, offset)
        pinWord(target, offset)
        clock.refresh(force = true)
        if (sentenceIndex == _currentSentenceIndex.value) {
            val item = prepared[sentenceIndex]
            val word = item?.timing?.wordAtOrAfter(offset)
            if (item != null && word != null && word.startFrame <= item.pcm.size.toLong()) {
                pendingWord = null
                seekToFrame(word.startFrame)
                return
            }
            return
        }
        skipToSentence(sentenceIndex)
    }

    /**
     * Resynthesize at [speed]. AudioTrack stays at [PlaybackRate.TRACK].
     * The current sentence buffer is dropped so two rates are never mixed.
     * Playback restarts at the current word when one is known.
     */
    fun setPlaybackSpeed(speed: Float) {
        val clamped = PlaybackRate.clamp(speed)
        if (clamped == speedFactor && _playbackSpeed.value == clamped) return
        val word = currentWordOffset()
        val index = _currentSentenceIndex.value
        speedFactor = clamped
        _playbackSpeed.value = clamped
        if (session == null) return
        pendingSeekFrame = null
        pendingWord = word?.let { PendingWordSeek(index, it) }
        prepared.clear()
        sentenceFinished.clear()
        sink.pause()
        sink.flush()
        _isPlaying.value = false
        if (engine.producesPcm || playWhenReady) {
            startCollectionFrom(index, abortInFlight = true)
        }
        session?.sentences?.firstOrNull { it.index == index }?.let { pinWord(it, word ?: 0) }
        clock.refresh(force = true)
    }

    fun seekToFrame(frame: Long) {
        val item = prepared[_currentSentenceIndex.value] ?: return
        val known = item.pcm.size.toLong()
        if (frame > known) {
            if (sentenceFinished.contains(item.sentence.index)) {
                pendingSeekFrame = null
                val end = known.coerceAtLeast(0L)
                loadIntoSink(item, startFrame = end)
                clock.refresh(force = true)
                return
            }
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
        clock.refresh(force = true)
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
        val item = prepared[_currentSentenceIndex.value]
        if (item == null) return pinned
        pinned = null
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
        pinned = null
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
        val wordSeek = pendingWord
        if (wordSeek != null && wordSeek.sentenceIndex == index) {
            val word = item.timing.wordAtOrAfter(wordSeek.charOffset)
            if (word != null && word.startFrame <= item.pcm.size.toLong()) {
                pendingWord = null
                seekToFrame(word.startFrame)
            }
        }
    }

    private fun seekSelfPlaying(target: QueuedSentence, offset: Int) {
        resumeCharOffset = offset
        pendingSeekFrame = null
        pendingWord = PendingWordSeek(target.index, offset)
        pinWord(target, offset)
        _isEnded.value = false
        _currentSentenceIndex.value = target.index
        sentenceFinished.remove(target.index)
        prepared.remove(target.index)
        clock.refresh(force = true)
        if (playWhenReady) startCollectionFrom(target.index, abortInFlight = true)
        else stopCollection()
    }

    private fun acceptSpoken(event: SynthesisQueueEvent.Spoken) {
        if (event.index != _currentSentenceIndex.value) return
        val sentence = session?.sentences?.firstOrNull { it.index == event.index } ?: return
        if (event.finished) {
            resumeCharOffset = 0
            if (playWhenReady) skipToSentence(event.index + 1, fromPlayheadEnd = true)
            return
        }
        val word = event.word
        if (word != null) {
            resumeCharOffset = word.start
            pinWord(sentence, word.start)
        }
        _isPlaying.value = playWhenReady
        clock.refresh(force = true)
    }

    private fun currentWordOffset(): Int? {
        val snap = snapshot() ?: return pendingWord?.takeIf { it.sentenceIndex == _currentSentenceIndex.value }?.charOffset
        val word = snap.timing.wordAtFrame(snap.atFrame) ?: return null
        return word.range.start
    }

    private fun pinWord(sentence: QueuedSentence, charOffset: Int) {
        val offset = WordTimingEstimator.wordStartAt(sentence.request.text, charOffset)
        val range = WordTimingEstimator.words(sentence.request.text).firstOrNull { offset in it }
            ?: TextRange(offset, (offset + 1).coerceAtMost(sentence.request.text.length))
        val timing = WordTimingEstimator.TimingMap(
            utteranceId = sentence.request.utteranceId,
            text = sentence.request.text,
            sampleRateHz = 1,
            totalFrames = 1,
            words = listOf(
                WordTimingEstimator.TimedWord(
                    range = range,
                    startFrame = 0,
                    endFrame = 1,
                    phonemeCount = 1,
                ),
            ),
        )
        pinned = PlayheadSnapshot(
            isPlaying = true,
            atFrame = 0,
            sentenceIndex = sentence.index,
            utteranceId = sentence.request.utteranceId,
            sampleRateHz = 1,
            sentence = sentence.sourceRange,
            timing = timing,
        )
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

    private fun startCollectionFrom(startIndex: Int, abortInFlight: Boolean = false) {
        val sentences = session?.sentences ?: return
        // A cancelled prefetch can leave a partial buffer that is not finished.
        // Keeping that key would skip the sentence forever and stall at its end.
        val pending = sentences.filter { it.index >= startIndex && !sentenceFinished.contains(it.index) }
        for (sentence in pending) prepared.remove(sentence.index)
        val previous = collectJob
        if (abortInFlight) {
            queue.cancelFrom(Int.MIN_VALUE)
            previous?.cancel()
        } else {
            queue.cancelFrom(startIndex)
        }
        collectJob = scope.launch {
            previous?.join()
            if (!engine.producesPcm && !playWhenReady) return@launch
            // System TTS plays inside speak() (QUEUE_FLUSH). A second speak() cuts off
            // the utterance, so this path never prefetches the next sentence.
            val toEnqueue = when {
                !engine.producesPcm -> pending.take(1)
                prefetchEnabled() -> pending
                else -> pending.take(1)
            }
            if (toEnqueue.isEmpty()) return@launch
            try {
                queue.enqueue(toEnqueue).collect { event ->
                    withContext(playbackDispatcher) {
                        when (event) {
                            is SynthesisQueueEvent.Chunk -> acceptSentenceAudio(event.item, complete = false)
                            is SynthesisQueueEvent.Ready -> {
                                readAloudLog("Ready index=${event.item.sentence.index}")
                                acceptSentenceAudio(event.item, complete = true)
                            }
                            is SynthesisQueueEvent.Spoken -> acceptSpoken(event)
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

private data class PendingWordSeek(val sentenceIndex: Int, val charOffset: Int)

internal fun readAloudLog(message: String) {
    try {
        android.util.Log.i("ReadAloud", message)
    } catch (_: Throwable) {
        // android.util.Log is a stub on the JVM unit-test classpath.
    }
}
