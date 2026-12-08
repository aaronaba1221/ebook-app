// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.lifecycle.ViewModel
import app.ebook.core.model.Locator
import app.ebook.core.model.NarrationGate
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.TurnWhileSpeaking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The only owner of the open book's reading state: the current [Locator], whether speech is
 * playing, and the "Continue reading aloud when turning pages" setting (off unless the reader turns it on).
 * [speech] is the one narration controller. A manual page turn consults [NarrationGate] and never starts speech.
 */
class ReaderSession(
    speech: SpeechController,
    private val clock: ReaderClock,
) : ViewModel() {
    /**
     * The activity is recreated on rotation. The ViewModel stays, but the new
     * screen has a new bridge. Play must call that bridge or synthesis never starts.
     */
    private var speech: SpeechController = speech

    fun bind(engine: TtsEngine) {
        speech = SpeechController(engine)
    }
    /** The next Play starts at the page on screen, not the playhead from before the turn. */
    private var playFromVisible = false

    /** Bumped on a turn and on a word tap, so a late page-start cannot overwrite the newer place. */
    private var visibleGeneration = 0

    data class State(
        val ready: Boolean = false,
        val touched: Boolean = false,
        val locator: Locator = Locator.reflowStart(),
        val play: Play = Play.IDLE,
        val continueWhenTurning: Boolean = false,
        val layout: ReaderLayout = ReaderLayout.SCROLL,
        val chromeVisible: Boolean = true,
        val legacyReader: Boolean = false,
        val voiceFollow: VoiceFollow = VoiceFollow.FOLLOWING,
        val pendingSeek: Boolean = false,
    )

    /**
     * FOLLOWING turns the page with the voice.
     * A manual turn while "Continue reading aloud when turning pages" is on seeks to the new page and stays FOLLOWING.
     * With it off, the turn pauses, parks on the new page, and sets DETACHED until Play or Back to voice.
     */
    enum class VoiceFollow { FOLLOWING, DETACHED }

    companion object {
        /** Hidden until this session has spoken, and hidden again while paused on the page in view. */
        fun showBackToVoice(follow: VoiceFollow, speaking: Boolean): Boolean =
            follow == VoiceFollow.DETACHED && speaking
    }

    enum class Play { IDLE, PLAYING, PAUSED }

    private val states = MutableStateFlow(State())
    val state: StateFlow<State> = states.asStateFlow()

    fun restore(locator: Locator, force: Boolean = false) {
        if (states.value.touched && !force) return
        val saved = when (locator.readerLayout()) {
            ReaderLayout.PAGED.name -> ReaderLayout.PAGED
            ReaderLayout.SCROLL.name -> ReaderLayout.SCROLL
            else -> states.value.layout
        }
        states.value = states.value.copy(
            ready = true,
            locator = locator.withReaderLayout(saved.name),
            layout = saved,
            pendingSeek = false,
            touched = if (force) false else states.value.touched,
        )
    }

    fun setContinueWhenTurning(enabled: Boolean) {
        states.value = states.value.copy(continueWhenTurning = enabled)
    }

    fun setLayout(layout: ReaderLayout, touch: Boolean = true) {
        val changed = layout != states.value.layout
        // Scroll to paged shows a different page. The next Play starts on that page.
        if (touch && changed) playFromVisible = true
        runCatching { android.util.Log.i("EbookTts", "reader-layout ${layout.name}") }
        states.value = states.value.copy(
            layout = layout,
            locator = states.value.locator.withReaderLayout(layout.name),
            touched = if (touch) true else states.value.touched,
        )
    }

    /** The previous WebView reader. Off by default, so text books open in Readium. */
    fun setLegacyReader(enabled: Boolean) {
        states.value = states.value.copy(legacyReader = enabled)
    }

    fun rejoinVoice() {
        states.value = states.value.copy(voiceFollow = VoiceFollow.FOLLOWING)
    }

    fun setZoom(zoom: Float) {
        val current = states.value
        states.value = current.copy(locator = current.locator.withZoom(zoom), touched = true, ready = true)
    }

    fun toggleChrome() {
        states.value = states.value.copy(chromeVisible = !states.value.chromeVisible)
    }

    fun noteScroll(scrollY: Int, maxScroll: Int?) {
        val current = states.value
        states.value = current.copy(
            locator = current.locator.withScroll(scrollY, maxScroll),
            touched = true,
            ready = true,
        )
    }

    /** The player reported whether audio is actually running. This does not start speech. */
    fun notePlayback(playing: Boolean) {
        val current = states.value
        val play = when {
            playing -> Play.PLAYING
            current.play == Play.PLAYING -> Play.PAUSED
            else -> current.play
        }
        states.value = current.copy(play = play)
    }

    /**
     * The player advanced to a sentence on its own. [charOffset] is the plan's source offset.
     * [text] keeps the progression and the highlight, so reopening the book returns to this word.
     */
    fun noteSpoken(sentenceIndex: Int, charOffset: Int, text: String = "") {
        val current = states.value
        if (current.play != Play.PLAYING) return
        if (current.voiceFollow != VoiceFollow.FOLLOWING) return
        val length = text.length
        val progressed = if (length > 1) {
            current.locator.copy(
                progression = (charOffset.coerceAtLeast(0).toDouble() / length).coerceIn(0.0, 1.0),
            )
        } else {
            current.locator
        }
        states.value = current.copy(
            locator = progressed.withResume(charOffset, sentenceIndex.coerceAtLeast(0), text.ifBlank { null }),
        )
    }

    fun noteSentence(index: Int, text: String) {
        val current = states.value
        val sentences = DisplayText.sentences(text)
        val safe = index.coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
        val char = sentences.getOrNull(safe)?.first ?: current.locator.charOffset()
        states.value = current.copy(locator = current.locator.withResume(char, safe, text))
    }

    /** A place change that is not a reader gesture: auto-follow advancing a PDF page, for example. */
    fun notePlace(locator: Locator, touch: Boolean = true) {
        states.value = states.value.copy(
            locator = locator,
            touched = if (touch) true else states.value.touched,
            ready = true,
        )
    }

    /**
     * Chevron, swipe, key, or edge tap. Speech that was stopped stays stopped.
     * Off pauses and parks the resume point on [next]. On seeks and keeps playing.
     */
    fun visibleToken(): Int = visibleGeneration

    /** True after a turn until Play consumes it. */
    fun pendingPageStart(): Boolean = playFromVisible

    fun turn(kind: PageTurn, next: Locator, text: String) {
        check(!NarrationGate.startsSpeech(kind)) { "a page turn must not start speech" }
        visibleGeneration++
        val current = states.value
        val quote = VisibleSpeech.quoteForTurn(text, next.progression, next.highlight)
        val visible = if (text.isBlank()) null else {
            val offset = VisibleSpeech.startOffset(text, next.progression, quote)
            val index = VisibleSpeech.sentenceIndex(text, offset)
            val sameResource = next.href.substringBefore('#') == current.locator.href.substringBefore('#')
            val char = if (sameResource && quote == null && (next.progression == null || next.progression == 0.0)) {
                // Same chapter, and the locator still names its opening. The visible-word scan will seek.
                null
            } else {
                DisplayText.sentences(text).getOrNull(index)?.first ?: offset
            }
            char?.let { index to it }
        }
        val parked = if (visible == null) {
            next.withResume(next.charOffset(), next.sentenceIndex(), null)
        } else {
            next.withResume(visible.second, visible.first, text)
        }
        val restart = visible?.let { (index, char) ->
            app.ebook.core.model.SeekTo(index, 0, sourceChar = char)
        }
        val action = NarrationGate.onPageTurn(current.play == Play.PLAYING, current.continueWhenTurning)
        if (action != TurnWhileSpeaking.SEEK) playFromVisible = true
        ebookTts("turn kind=$kind action=$action offset=${parked.charOffset()} playFromVisible=$playFromVisible")
        when (action) {
            TurnWhileSpeaking.MOVE -> {
                restart?.let { speech.seekTo(it) }
                states.value = current.copy(
                    locator = parked,
                    touched = true,
                    ready = true,
                    pendingSeek = false,
                    voiceFollow = if (current.play == Play.PLAYING) VoiceFollow.DETACHED else VoiceFollow.FOLLOWING,
                )
            }
            TurnWhileSpeaking.PAUSE -> {
                speech.pause()
                restart?.let { speech.seekTo(it) }
                states.value = current.copy(
                    locator = parked,
                    play = Play.PAUSED,
                    touched = true,
                    ready = true,
                    pendingSeek = false,
                    voiceFollow = VoiceFollow.DETACHED,
                )
            }
            TurnWhileSpeaking.SEEK -> {
                if (restart == null) {
                    states.value = current.copy(
                        locator = parked,
                        touched = true,
                        ready = true,
                        pendingSeek = true,
                        voiceFollow = VoiceFollow.FOLLOWING,
                    )
                } else {
                    speech.seekTo(restart)
                    states.value = current.copy(
                        locator = parked,
                        play = Play.PLAYING,
                        touched = true,
                        ready = true,
                        pendingSeek = false,
                        voiceFollow = VoiceFollow.FOLLOWING,
                    )
                }
            }
        }
    }

    fun onTextReady(text: String, title: String?) {
        val current = states.value
        if (!current.pendingSeek || text.isBlank()) return
        val char = NarrationGate.resumeChar(text.length, current.locator.progression?.toFloat() ?: 0f)
        val parked = current.locator.withResume(char, 0, text)
        speech.seekTo(app.ebook.core.model.SeekTo(parked.sentenceIndex(), parked.charOffset()))
        states.value = current.copy(locator = parked, pendingSeek = false)
    }

    /**
     * Parks Play on [charOffset] inside [text]. [token] is the generation captured when the page
     * changed. A newer turn or a word tap makes this a no-op.
     * Offset 0 is a real start: the first sentence of the page.
     */
    fun armVisible(text: String, charOffset: Int, token: Int = visibleGeneration) {
        if (token != visibleGeneration) {
            ebookTts("page-start stale token=$token current=$visibleGeneration")
            return
        }
        val current = states.value
        val char = if (text.isBlank()) {
            charOffset.coerceAtLeast(0)
        } else {
            val at = charOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
            DecorationPlanner.wordRange(text, at).first
        }
        val index = if (text.isBlank()) 0 else VisibleSpeech.sentenceIndex(text, char)
        val parked = current.locator.withResume(char, index, text.ifBlank { null })
        val playingThrough = current.play == Play.PLAYING && current.continueWhenTurning
        if (playingThrough) {
            val held = current.locator.charOffset()
            // A flicker back to the chapter heading must not rewind speech that is already underway.
            if (char <= 1 && held > 80) {
                ebookTts("page-start ignore rewind offset=$char held=$held")
                return
            }
            if (char != held) {
                speech.seekTo(app.ebook.core.model.SeekTo(index, 0, sourceChar = char))
            }
            playFromVisible = false
        } else {
            if (current.play == Play.PLAYING) speech.pause()
            playFromVisible = true
        }
        ebookTts("page-start offset=$char sentence=$index playing=$playingThrough")
        states.value = current.copy(locator = parked, touched = true, ready = true)
    }

    fun play(source: NarrationSource, text: String, title: String?) {
        val current = states.value
        val anchored = playFromVisible || source == NarrationSource.TAP_WORD
        playFromVisible = false
        ebookTts("play source=$source startAtLocator=$anchored offset=${current.locator.charOffset()}")
        val request = SpeechRequest(source, text, title, current.locator, startAtLocator = anchored)
        if (!speech.start(source, request)) return
        states.value = current.copy(
            play = Play.PLAYING,
            pendingSeek = false,
            ready = true,
            voiceFollow = VoiceFollow.FOLLOWING,
        )
    }

    fun pause() {
        speech.pause()
        val current = states.value
        if (current.play == Play.PLAYING) {
            states.value = current.copy(play = Play.PAUSED)
        }
    }

    fun tapWord(text: String, charOffset: Int, title: String?) {
        visibleGeneration++
        val current = states.value
        val index = if (text.isBlank()) current.locator.sentenceIndex() else VisibleSpeech.sentenceIndex(text, charOffset)
        val word = if (text.isBlank()) charOffset else DecorationPlanner.wordRange(text, charOffset).first
        val parked = current.locator.withResume(word, index, text.ifBlank { null })
        ebookTts("tap-word offset=$word sentence=$index")
        states.value = current.copy(locator = parked, touched = true)
        play(NarrationSource.TAP_WORD, text, title)
    }

    /**
     * Play-bar Previous/Next. Moves one sentence. Does not turn the page and does not start speech.
     * While audio is active the engine is told to skip; while idle only the resume point moves.
     */
    fun skipSentence(forward: Boolean, sentences: List<IntRange>, text: String) {
        val current = states.value
        val ranges = sentences.ifEmpty { DisplayText.sentences(text) }
        val currentIndex = current.locator.sentenceIndex()
        val nextIndex = if (ranges.isEmpty()) {
            currentIndex
        } else when (NarrationGate.playBar(forward)) {
            app.ebook.core.model.SentenceStep.BACK -> (currentIndex - 1).coerceAtLeast(0)
            app.ebook.core.model.SentenceStep.FORWARD -> (currentIndex + 1).coerceAtMost(ranges.lastIndex)
        }
        val char = ranges.getOrNull(nextIndex)?.first ?: current.locator.charOffset()
        val parked = current.locator.withResume(char, nextIndex, text.ifBlank { null })
        if (current.play != Play.IDLE) speech.skip(forward, currentIndex)
        states.value = current.copy(locator = parked, touched = true, ready = true)
    }

    /** The voice finished a chapter and the reader is following. This source is allowed to start speech. */
    fun follow(source: NarrationSource, next: Locator, text: String, title: String?) {
        val parked = next.withResume(0, 0, text.ifBlank { null })
        playFromVisible = true
        states.value = states.value.copy(
            locator = parked,
            play = Play.PLAYING,
            touched = true,
            ready = true,
            pendingSeek = false,
            voiceFollow = VoiceFollow.FOLLOWING,
        )
        play(source, text, title)
    }

    fun highlightOffset(startedAtMs: Long, durationMs: Long, length: Int): Int =
        HighlightClock.offset(clock, startedAtMs, durationMs, length)
}
