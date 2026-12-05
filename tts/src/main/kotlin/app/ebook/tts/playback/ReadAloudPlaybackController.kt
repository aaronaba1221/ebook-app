// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.SeekTo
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
    private val commandLock: Any = Any(),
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

    /** Only this sentence is cut. Later prefetched sentences start at the first word. */
    private var cutSentence: Int? = null

    private val queue = LookaheadSynthesisQueue(
        engine,
        lookahead,
        prefetchEnabled,
        playbackSpeed = { speedFactor },
        speakFromChar = { index -> if (index == cutSentence) resumeCharOffset else 0 },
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
    private val timeline = PlaybackTimeline()
    private var held: PlayheadSnapshot? = null
    private var sinkLoading = false
    private var trimming = false
    /** pause() inside a seek reports the old buffer as ended and must not start another skip. */
    private var ignoreEnded = false
    private var stopped = false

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
    /**
     * Every play, seek, skip, tap, and page-start that needs new audio asks this worker
     * to start it. The worker is the only caller of [LookaheadSynthesisQueue.enqueue].
     * It joins the previous collector before starting the next one.
     */
    private val collectionRequests = Channel<Unit>(Channel.CONFLATED)
    private val collectionGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private var requestedStart = 0
    /** Sink pause/play reports the playhead on the calling thread. Advancing inline would re-enter [commandLock]. */
    private val sentenceAdvanceQueued = AtomicBoolean(false)
    private val advances = AdvanceGuard()
    private var playWhenReady = false
    private var pausedForTransientFocus = false
    private var pauseReason: ReadAloudPauseReason? = null

    init {
        scope.launch {
            for (ignored in collectionRequests) {
                val token = collectionGeneration.get()
                val start = requestedStart
                val previous = collectJob
                try {
                    previous?.join()
                    if (token != collectionGeneration.get() || stopped) continue
                    coroutineContext.ensureActive()
                    val job = launchCollection(start, token)
                    synchronized(commandLock) {
                        if (token == collectionGeneration.get()) collectJob = job else job.cancel()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    recoverFromCollectorFailure(error)
                }
            }
        }
        sink.setListener { frame, _, ended ->
            // load() pauses the old buffer, which looks like the sentence ended.
            // Acting on that cancels the seek that caused the load.
            if (trimming || sinkLoading || ignoreEnded) return@setListener
            val heard = timeline.locate(frame)
            if (heard != null && pendingSeekFrame == null) {
                val heardIndex = heard.segment.sentenceIndex
                val currentIndex = _currentSentenceIndex.value
                // The playhead is still in the sentence that just finished. Snapping
                // the index backward, then advancing again, flips the media item forever.
                val snapBack = heardIndex < currentIndex && sentenceFinished.contains(heardIndex)
                if (!snapBack && heardIndex != currentIndex) {
                    _currentSentenceIndex.value = heardIndex
                    appendIfNextPrepared()
                    scheduleAhead()
                    releasePlayedAudio()
                }
            }
            val index = _currentSentenceIndex.value
            if (ended && playWhenReady && sentenceFinished.contains(index)) {
                if (sentenceAdvanceQueued.compareAndSet(false, true)) {
                    val next = index + 1
                    scope.launch {
                        try {
                            skipToSentence(next, fromPlayheadEnd = true)
                        } finally {
                            sentenceAdvanceQueued.set(false)
                        }
                    }
                }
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
        timeline.reset(0L)
        held = null
        stopped = false
        sentenceFinished.clear()
        advances.reset()
        pendingSeekFrame = null
        sink.pause()
        sink.flush()
        this.session = session
        playWhenReady = false
        pausedForTransientFocus = false
        pauseReason = null
        _isPlaying.value = false
        _isEnded.value = false
        val startSentence = when (armed) {
            null -> session.sentences.minByOrNull { it.index }
            else -> session.sentences.firstOrNull { it.index == armed }
                ?: session.sentences.minByOrNull { kotlin.math.abs(it.index - armed) }
        }
        val offset = if (armed != null && startSentence != null) {
            WordTimingEstimator.wordStartAt(startSentence.request.text, armedAt)
        } else {
            0
        }
        resumeCharOffset = offset
        cutSentence = if (offset > 0) startSentence?.index else null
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
        stopped = false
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
        if (preparedCurrent != null && preparedCurrent.pcm.isNotEmpty() &&
            timeline.contains(preparedCurrent.sentence.index)
        ) {
            if (!sink.isPlaying) sink.play()
            _isPlaying.value = true
            clock.refresh(force = true)
        } else if (preparedCurrent != null && preparedCurrent.pcm.isNotEmpty()) {
            startCurrent(preparedCurrent)
        } else {
            // A collector left running by the previous activity drops every event
            // once its generation no longer matches. Play has to start a new one.
            readAloudLog(
                "play synthesize index=${_currentSentenceIndex.value} armed=$armedSentence " +
                    "sentences=${session?.sentences?.size ?: 0}",
            )
            startCollectionFrom(_currentSentenceIndex.value, abortInFlight = collectJob?.isActive == true)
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
        stopped = true
        held = null
        timeline.reset(0L)
        sink.pause()
        sink.flush()
        _isPlaying.value = false
        if (_hasAudioFocus.value) {
            focus.abandon()
            _hasAudioFocus.value = false
        }
        clock.refresh()
    }

    /**
     * Synthesise the sentences just past the playhead. The service calls this on
     * the player looper so a stopped activity does not stall the chapter after
     * the first prefetched window.
     */
    fun keepAhead() {
        if (!playWhenReady || session == null) return
        scheduleAhead(finishedJob = false)
    }

    fun skipToNext() = seekTo(SeekTo(_currentSentenceIndex.value + 1))

    fun skipToPrevious() = seekTo(SeekTo((_currentSentenceIndex.value - 1).coerceAtLeast(0)))

    /**
     * Sentence skip, word seek, and a Media3 seek all enter here.
     * A frame seeks inside the current sentence's samples. Any other target
     * moves to that sentence and, once its audio exists, to [SeekTo.spokenOffset] or [SeekTo.frame].
     */
    fun seekTo(target: SeekTo) = synchronized(commandLock) { seekToNow(target) }

    private fun seekToNow(target: SeekTo) {
        val sentences = session?.sentences ?: return
        if (sentences.isEmpty()) return
        val min = sentences.minOf { it.index }
        val max = sentences.maxOf { it.index }
        if (target.sentenceIndex > max) {
            skipToSentence(target.sentenceIndex)
            return
        }
        val index = target.sentenceIndex.coerceIn(min, max)
        val frame = target.frame
        val same = index == _currentSentenceIndex.value
        if (same && frame != null) {
            seekToFrame(frame)
            return
        }
        if (!same) {
            pendingSeekFrame = frame
            if (target.spokenOffset > 0) pendingWord = PendingWordSeek(index, target.spokenOffset)
            skipToSentence(index)
            if (frame != null) pendingSeekFrame = frame
            if (target.spokenOffset > 0) pendingWord = PendingWordSeek(index, target.spokenOffset)
            val item = prepared[index]
            if (item != null && frame != null && frame <= item.pcm.size.toLong()) {
                seekToFrame(frame)
            } else if (item != null && target.spokenOffset > 0) {
                val word = item.timing.wordAtOrAfter(target.spokenOffset)
                if (word != null && word.startFrame <= item.pcm.size.toLong()) {
                    pendingWord = null
                    seekToFrame(word.startFrame)
                }
            }
            return
        }
        seekToWord(index, target.spokenOffset)
    }

    fun skipToSentence(index: Int, fromPlayheadEnd: Boolean = false) =
        synchronized(commandLock) { skipToSentenceNow(index, fromPlayheadEnd) }

    private fun skipToSentenceNow(index: Int, fromPlayheadEnd: Boolean = false) {
        val sentences = session?.sentences ?: return
        val keepWord = pendingWord?.takeIf { it.sentenceIndex == index }
        if (keepWord == null) {
            resumeCharOffset = 0
            if (cutSentence != index) cutSentence = null
        } else {
            resumeCharOffset = keepWord.charOffset
            cutSentence = index
        }
        if (sentences.isEmpty()) {
            finishChapter()
            return
        }
        val min = sentences.minOf { it.index }
        val max = sentences.maxOf { it.index }
        if (fromPlayheadEnd && advances.repeated(_currentSentenceIndex.value, index)) {
            finishChapter()
            return
        }
        if (index > max) {
            finishChapter()
            return
        }
        if (fromPlayheadEnd && !canSpeak(index)) {
            sentenceFinished.add(index)
            skipToSentenceNow(index + 1, fromPlayheadEnd = true)
            return
        }
        _isEnded.value = false
        pendingSeekFrame = null
        if (pendingWord?.sentenceIndex != index.coerceAtLeast(min)) pendingWord = null
        val clamped = index.coerceAtLeast(min)
        if (!fromPlayheadEnd && clamped == _currentSentenceIndex.value && prepared[clamped] != null) {
            return
        }
        val item = prepared[clamped]
        val stillArriving = item != null &&
            !sentenceFinished.contains(clamped) &&
            collectJob?.isActive == true
        if (item != null && (sentenceFinished.contains(clamped) || stillArriving)) {
            // Drop sentences the old producer would still synthesise before [clamped].
            queue.cancelFrom(clamped + lookahead + 1)
            prepared.keys.filter { it < clamped }.forEach { prepared.remove(it) }
            val tail = timeline.lastSentenceIndex
            if (fromPlayheadEnd && tail != null && tail + 1 == clamped && !timeline.contains(clamped)) {
                appendSentence(item)
                _currentSentenceIndex.value = clamped
                if (playWhenReady && !sink.isPlaying) {
                    sink.play()
                    _isPlaying.value = true
                }
                clock.refresh(force = true)
            } else if (fromPlayheadEnd && timeline.contains(clamped)) {
                _currentSentenceIndex.value = clamped
                clock.refresh(force = true)
            } else if (playWhenReady) {
                startCurrent(item)
            } else {
                sink.pause()
                loadIntoSink(item, startFrame = wordStartFrame(item))
                _currentSentenceIndex.value = clamped
                clock.refresh(force = true)
            }
            } else if (fromPlayheadEnd) {
            // The next sentence is not in the track yet. Stay in PLAYING so the
            // session does not flash PAUSED and cut the buffer between items.
            _currentSentenceIndex.value = clamped
            _isPlaying.value = playWhenReady
            if (collectJob?.isActive != true) {
                scope.launch { startCollectionFrom(clamped, abortInFlight = false) }
            }
            clock.refresh(force = true)
        } else {
            _currentSentenceIndex.value = clamped
            // A finished sentence whose audio was discarded (skip back) has to be
            // synthesised again. Leaving it in sentenceFinished makes the collector
            // skip it and the sink stay empty.
            sentenceFinished.remove(clamped)
            prepared.remove(clamped)
            prepared.keys.filter { it < clamped }.forEach { prepared.remove(it) }
            // Drop the old timeline before the new audio arrives, but keep [held]
            // so a poll does not clear the highlight or read a stale playhead.
            timeline.reset(0L)
            ignoreEnded = true
            try {
                sink.pause()
                sink.flush()
            } finally {
                ignoreEnded = false
            }
            // A skip, a speed change, or a page seek is not Pause. Stay in the
            // playing state while the new audio is synthesised.
            _isPlaying.value = playWhenReady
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
        timeline.reset(0L)
        held = null
        sentenceFinished.clear()
        ignoreEnded = true
        try {
            sink.pause()
            sink.flush()
        } finally {
            ignoreEnded = false
        }
        _isPlaying.value = playWhenReady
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
        appendIfNextPrepared()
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
        if (stopped) return null
        // A poll during load would pair the new sentence with the old playhead.
        if (sinkLoading) return held
        val hit = timeline.locate(sink.playheadFrame)
        if (hit != null) {
            val item = prepared[hit.segment.sentenceIndex]
            val timing = item?.timing ?: pinned?.timing ?: return held
            val snap = PlayheadSnapshot(
                isPlaying = _isPlaying.value,
                atFrame = hit.localFrame,
                sentenceIndex = hit.segment.sentenceIndex,
                utteranceId = hit.segment.utteranceId,
                sampleRateHz = hit.segment.sampleRateHz,
                sentence = hit.segment.sentence,
                timing = timing,
            )
            held = snap
            pinned = null
            return snap
        }
        return held ?: pinned
    }

    override fun close() {
        stop()
        clock.close()
        sink.close()
        prepared.clear()
        timeline.reset(0L)
        held = null
        pinned = null
        session = null
    }

    /**
     * First clause of the current sentence starts playback. Later clauses append.
     * A sentence that is not current is only retained for seek and for when we
     * land on it.
     */
    private fun finishChapter() {
        playWhenReady = false
        _isEnded.value = true
        _isPlaying.value = false
        ignoreEnded = true
        try {
            sink.pause()
        } finally {
            ignoreEnded = false
        }
        clock.refresh()
    }

    /** A run of stars or other punctuation is not a sentence the voice can say. */
    private fun canSpeak(index: Int): Boolean {
        val text = session?.sentences?.firstOrNull { it.index == index }?.request?.text ?: return false
        return text.any { it.isLetterOrDigit() }
    }

    private fun acceptSentenceAudio(item: SynthesizedSentence, complete: Boolean) {
        val index = item.sentence.index
        if (!canSpeak(index) || (complete && item.pcm.isEmpty())) {
            prepared.remove(index)
            sentenceFinished.add(index)
            if (playWhenReady && index >= _currentSentenceIndex.value) {
                skipToSentence(index + 1, fromPlayheadEnd = true)
            }
            return
        }
        val previous = prepared[index]
        prepared[index] = item
        if (complete) sentenceFinished.add(index)
        if (index != _currentSentenceIndex.value) {
            if (previous != null && timeline.lastSentenceIndex == index && item.pcm.size > previous.pcm.size) {
                val added = item.pcm.size - previous.pcm.size
                sink.append(item.pcm.copyOfRange(previous.pcm.size, item.pcm.size))
                timeline.extendTail(added.toLong(), item.timing.words)
                return
            }
            val tail = timeline.lastSentenceIndex
            if (previous == null && tail != null &&
                index == _currentSentenceIndex.value + 1 &&
                tail == _currentSentenceIndex.value &&
                pendingSeekFrame == null && pendingWord == null && !timeline.contains(index)
            ) {
                appendSentence(item)
                if (playWhenReady && !sink.isPlaying) {
                    sink.play()
                    _isPlaying.value = true
                }
            }
            return
        }
        if (previous == null) {
            if (playWhenReady) {
                startCurrent(item)
            } else {
                sink.pause()
                loadIntoSink(item, startFrame = 0L)
                _currentSentenceIndex.value = index
                appendIfNextPrepared()
                clock.refresh()
            }
        } else if (item.pcm.size > previous.pcm.size && timeline.lastSentenceIndex == index) {
            val added = item.pcm.size - previous.pcm.size
            sink.append(item.pcm.copyOfRange(previous.pcm.size, item.pcm.size))
            timeline.extendTail(added.toLong(), item.timing.words)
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
            val pcm = item.pcm.size.toLong()
            val frame = when {
                word == null -> null
                word.startFrame <= pcm -> word.startFrame
                item.timing.totalFrames > pcm && item.timing.totalFrames > 0L ->
                    word.startFrame * pcm / item.timing.totalFrames
                else -> null
            }
            if (frame != null) {
                if (word != null && word.startFrame <= pcm) pendingWord = null
                seekToFrame(frame)
            }
        }
    }

    private fun seekSelfPlaying(target: QueuedSentence, offset: Int) {
        resumeCharOffset = offset
        cutSentence = if (offset > 0) target.index else null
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
            if (event.index == cutSentence) cutSentence = null
            resumeCharOffset = 0
            if (playWhenReady) skipToSentence(event.index + 1, fromPlayheadEnd = true)
            return
        }
        val word = event.word
        if (word != null) {
            resumeCharOffset = word.start
            cutSentence = sentence.index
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

    /** Frame of the tapped word, or 0 when this sentence is not waiting on one. */
    private fun wordStartFrame(item: SynthesizedSentence): Long {
        val pending = pendingWord?.takeIf { it.sentenceIndex == item.sentence.index } ?: return 0L
        val word = item.timing.wordAtOrAfter(pending.charOffset) ?: return -1L
        val pcm = item.pcm.size.toLong()
        if (word.startFrame > pcm) {
            // The map describes the whole sentence; this chunk is only the start.
            // Land proportionally now, and leave the seek pending for the finished audio.
            val timeline = item.timing.totalFrames
            if (timeline <= pcm || timeline <= 0L) return -1L
            return word.startFrame * pcm / timeline
        }
        pendingWord = null
        return word.startFrame
    }

    private fun startCurrent(item: SynthesizedSentence) {
        val frame = wordStartFrame(item)
        if (frame < 0L) {
            // The synth chunk does not contain the tapped word yet. Playing from 0
            // shows that word and then jumps back to the start of the chunk.
            _currentSentenceIndex.value = item.sentence.index
            clock.refresh()
            return
        }
        loadIntoSink(item, startFrame = frame)
        _currentSentenceIndex.value = item.sentence.index
        sink.play()
        _isPlaying.value = true
        appendIfNextPrepared()
        scheduleAhead()
        clock.refresh()
    }

    private fun loadIntoSink(item: SynthesizedSentence, startFrame: Long) {
        sink.configure(item.sampleRateHz)
        val start = startFrame.coerceIn(0L, item.pcm.size.toLong()).toInt()
        val remaining = if (start >= item.pcm.size) ShortArray(0) else item.pcm.copyOfRange(start, item.pcm.size)
        sinkLoading = true
        try {
            sink.load(remaining, startFrame = start.toLong())
            timeline.reset(start.toLong())
            timeline.append(
                sentenceIndex = item.sentence.index,
                utteranceId = item.sentence.request.utteranceId,
                sentence = item.sentence.sourceRange,
                frameCount = remaining.size.toLong(),
                timingOrigin = start.toLong(),
                sampleRateHz = item.sampleRateHz,
                words = item.timing.words,
            )
        } finally {
            sinkLoading = false
        }
    }

    /** Hands the next sentence to the live track. Does not flush. */
    private fun appendSentence(item: SynthesizedSentence) {
        if (item.pcm.isEmpty() || timeline.contains(item.sentence.index)) return
        sink.append(item.pcm)
        timeline.append(
            sentenceIndex = item.sentence.index,
            utteranceId = item.sentence.request.utteranceId,
            sentence = item.sentence.sourceRange,
            frameCount = item.pcm.size.toLong(),
            timingOrigin = 0L,
            sampleRateHz = item.sampleRateHz,
            words = item.timing.words,
        )
    }

    /**
     * Drops sentences the listener has already heard once the track is holding a long buffer.
     * The native AudioTrack copy is released by reloading from the current sentence.
     */
    private fun releasePlayedAudio() {
        val rate = sink.sampleRateHz
        if (rate <= 0 || sink.retainedFrames() < rate * 20L || trimming) return
        val current = _currentSentenceIndex.value
        prepared.keys.filter { it < current - 1 }.forEach { prepared.remove(it) }
        val item = prepared[current] ?: return
        val hit = timeline.locate(sink.playheadFrame) ?: return
        if (hit.segment.sentenceIndex != current) return
        val wasPlaying = playWhenReady
        trimming = true
        try {
            loadIntoSink(item, startFrame = hit.localFrame)
            appendIfNextPrepared()
            if (wasPlaying) {
                sink.play()
                _isPlaying.value = true
            }
        } finally {
            trimming = false
        }
    }

    private fun appendIfNextPrepared() {
        val current = _currentSentenceIndex.value
        if (timeline.lastSentenceIndex != current || timeline.contains(current + 1)) return
        val next = prepared[current + 1] ?: return
        appendSentence(next)
    }

    /**
     * Asks the single collection worker to speak from [startIndex].
     * [abortInFlight] cancels the current collector now. The worker joins that job,
     * then starts the enqueue. A newer request invalidates this one.
     */
    private fun startCollectionFrom(startIndex: Int, abortInFlight: Boolean = false) {
        val sentences = session?.sentences ?: return
        // A cancelled prefetch can leave a partial buffer that is not finished.
        // Keeping that key would skip the sentence forever and stall at its end.
        val pending = sentences.filter { it.index >= startIndex && !sentenceFinished.contains(it.index) }
        for (sentence in pending) prepared.remove(sentence.index)
        if (abortInFlight) {
            queue.cancelFrom(Int.MIN_VALUE)
            collectJob?.cancel()
        } else {
            queue.cancelFrom(startIndex)
        }
        requestedStart = startIndex
        collectionGeneration.incrementAndGet()
        collectionRequests.trySend(Unit)
    }

    private fun launchCollection(startIndex: Int, token: Int): Job = scope.launch {
        if (token != collectionGeneration.get()) return@launch
        if (!engine.producesPcm && !playWhenReady) return@launch
        coroutineContext.ensureActive()
        val sentences = session?.sentences ?: return@launch
        val pending = sentences.filter { it.index >= startIndex && !sentenceFinished.contains(it.index) }
        // System TTS plays inside speak() (QUEUE_FLUSH). A second speak() cuts off
        // the utterance, so this path never prefetches the next sentence.
        val toEnqueue = when {
            !engine.producesPcm -> pending.take(1)
            // Only the sentence in the speakers and the ones just ahead. The rest
            // is synthesised as the playhead moves, so a chapter is not one PCM buffer.
            prefetchEnabled() -> pending.take(lookahead + 1)
            else -> pending.take(1)
        }
        if (toEnqueue.isEmpty()) return@launch
        try {
            queue.enqueue(toEnqueue).collect { event ->
                if (token != collectionGeneration.get()) return@collect
                withContext(playbackDispatcher) {
                    if (token != collectionGeneration.get()) return@withContext
                    when (event) {
                        is SynthesisQueueEvent.Chunk -> acceptSentenceAudio(event.item, complete = false)
                        is SynthesisQueueEvent.Ready -> {
                            readAloudLog("Ready index=${event.item.sentence.index}")
                            acceptSentenceAudio(event.item, complete = true)
                        }
                        is SynthesisQueueEvent.Spoken -> acceptSpoken(event)
                        is SynthesisQueueEvent.Failed -> {
                            sentenceFinished.add(event.index)
                            val existing = prepared[event.index]
                            if (existing == null || existing.pcm.isEmpty()) {
                                prepared.remove(event.index)
                                if (playWhenReady && event.index >= _currentSentenceIndex.value) {
                                    skipToSentence(event.index + 1, fromPlayheadEnd = true)
                                }
                            }
                        }
                    }
                }
            }
            withContext(playbackDispatcher) {
                if (token == collectionGeneration.get()) scheduleAhead(finishedJob = true)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            recoverFromCollectorFailure(error)
        }
    }

    /** Synthesise the sentence just past the playhead, and drop audio already heard. */
    private fun scheduleAhead(finishedJob: Boolean = false) {
        val current = _currentSentenceIndex.value
        prepared.keys.filter { it < current - 1 }.forEach { prepared.remove(it) }
        val sentences = session?.sentences ?: return
        // Prefetch off keeps a single sentence in flight. The playhead end asks for the next one.
        val horizon = if (prefetchEnabled()) current + lookahead + 1 else current
        val missing = sentences.firstOrNull {
            it.index in current..horizon &&
                prepared[it.index] == null &&
                !sentenceFinished.contains(it.index)
        } ?: return
        val producingThis = !finishedJob &&
            collectJob?.isActive == true &&
            requestedStart <= missing.index
        if (producingThis) return
        startCollectionFrom(missing.index, abortInFlight = false)
    }

    private fun recoverFromCollectorFailure(error: Exception) {
        playbackLog("collector failed: ${error.message}")
        playWhenReady = false
        _isPlaying.value = false
    }

    private fun stopCollection() {
        collectionGeneration.incrementAndGet()
        queue.cancelFrom(Int.MIN_VALUE)
        collectJob?.cancel()
    }
}

private data class PendingWordSeek(val sentenceIndex: Int, val charOffset: Int)

internal fun readAloudLog(message: String) {
    playbackLog(message)
}

private fun playbackLog(message: String) {
    try {
        android.util.Log.i("ReadAloud", message)
        android.util.Log.i("EbookTts", message)
    } catch (_: Throwable) {
        // android.util.Log is a stub on the JVM unit-test classpath.
    }
}
