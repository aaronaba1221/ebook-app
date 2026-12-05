// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.BookFormat
import app.ebook.core.model.LegacyReadingPosition
import app.ebook.core.model.Locator
import app.ebook.core.model.LocatorMigration
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.SeekTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderSessionTest {
    private val text = "One sentence. Two sentence. Three sentence."
    private val sentences = listOf(0 until 13, 14 until 27, 28 until 44)

    private fun session(clock: ManualClock = ManualClock()): Pair<ReaderSession, FakeTts> {
        val engine = FakeTts()
        return ReaderSession(SpeechController(engine), clock) to engine
    }

    private fun nextPage() = Locator.reflow(href = "spine/1.xhtml", progression = 0.0)
        .withResume(0, 0)

    @Test fun playAfterRebindUsesTheEngineFromTheNewScreen() {
        val clock = ManualClock()
        val first = FakeTts()
        val second = FakeTts()
        val session = ReaderSession(SpeechController(first), clock)
        session.bind(first)
        session.play(NarrationSource.PLAY_BUTTON, text, "Chapter")
        session.bind(second)
        session.play(NarrationSource.PLAY_BUTTON, text, "Chapter")
        assertEquals(1, first.starts.size)
        assertEquals(1, second.starts.size)
        assertEquals(NarrationSource.PLAY_BUTTON, second.starts.single().source)
        val tapped = Locator.fixed(0, 0, "application/pdf").withResume(1507, 2, "A long page of text.")
        assertEquals(1507, tapped.inPageOffset())
        assertEquals(1507, tapped.charOffset())
    }

    @Test fun switchingToPagedStartsTheNextPlayOnTheShownPage() {
        val (session, _) = session()
        session.restore(Locator.reflowStart().withResume(2231, 4, text))
        session.setLayout(ReaderLayout.SCROLL, touch = false)
        session.setLayout(ReaderLayout.PAGED)
        assertTrue(session.pendingPageStart())
    }

    @Test fun aPageTurnNeverStartsSpeech() {
        val (session, engine) = session()
        session.restore(Locator.reflowStart().withResume(4, 0, text))
        session.play(NarrationSource.PLAY_BUTTON, text, "Chapter")
        assertEquals(1, engine.starts.size)
        for (kind in PageTurn.entries) {
            session.turn(kind, nextPage(), text)
            session.setContinueWhenTurning(true)
            session.notePlayback(true)
            session.turn(kind, nextPage(), text)
            session.setContinueWhenTurning(false)
        }
        assertEquals(1, engine.starts.size)
        assertTrue(engine.starts.single().source == NarrationSource.PLAY_BUTTON)
    }

    @Test fun turningWhileSpeakingPausesWhenTheSettingIsOffAndSeeksWhenItIsOn() {
        val (paused, pauseEngine) = session()
        paused.restore(Locator.reflowStart())
        paused.play(NarrationSource.PLAY_BUTTON, text, null)
        paused.setContinueWhenTurning(false)
        paused.turn(PageTurn.EDGE_TAP, nextPage(), text)
        assertEquals(1, pauseEngine.pauses)
        assertEquals(listOf(SeekTo(0, 0, sourceChar = 0)), pauseEngine.seeks)
        assertEquals(ReaderSession.Play.PAUSED, paused.state.value.play)
        assertEquals(ReaderSession.VoiceFollow.DETACHED, paused.state.value.voiceFollow)
        assertEquals("spine/1.xhtml", paused.state.value.locator.href)
        assertEquals(0, paused.state.value.locator.charOffset())
        assertEquals(1, pauseEngine.starts.size)

        val (seeking, seekEngine) = session()
        seeking.restore(Locator.reflowStart())
        seeking.play(NarrationSource.MEDIA_KEY, text, null)
        seeking.setContinueWhenTurning(true)
        seeking.turn(PageTurn.SWIPE, nextPage(), text)
        assertEquals(0, seekEngine.pauses)
        assertEquals(listOf(SeekTo(0, 0, sourceChar = 0)), seekEngine.seeks)
        assertEquals(ReaderSession.Play.PLAYING, seeking.state.value.play)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, seeking.state.value.voiceFollow)
        assertEquals("spine/1.xhtml", seeking.state.value.locator.href)
        assertEquals(0, seeking.state.value.locator.charOffset())
        assertEquals(1, seekEngine.starts.size)

        val (idle, idleEngine) = session()
        idle.restore(Locator.reflowStart())
        idle.setContinueWhenTurning(true)
        idle.turn(PageTurn.CHEVRON, nextPage(), text)
        assertTrue(idleEngine.starts.isEmpty())
        assertEquals(listOf(SeekTo(0, 0, sourceChar = 0)), idleEngine.seeks)
        assertEquals(0, idleEngine.pauses)
        assertEquals(ReaderSession.Play.IDLE, idle.state.value.play)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, idle.state.value.voiceFollow)
        assertFalse(ReaderSession.showBackToVoice(ReaderSession.VoiceFollow.DETACHED, speaking = false))
        assertTrue(ReaderSession.showBackToVoice(ReaderSession.VoiceFollow.DETACHED, speaking = true))
    }

    @Test fun aSeekAcrossChaptersWaitsForTheNewTextAndStillDoesNotStart() {
        val (session, engine) = session()
        session.restore(Locator.reflowStart())
        session.play(NarrationSource.PLAY_BUTTON, text, "One")
        session.setContinueWhenTurning(true)
        session.turn(PageTurn.CHEVRON, Locator.reflow(href = "spine/3.xhtml", progression = 0.5), "")
        assertTrue(session.state.value.pendingSeek)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
        assertEquals(1, engine.starts.size)
        assertTrue(engine.seeks.isEmpty())
        session.onTextReady("abcdef", "Three")
        assertFalse(session.state.value.pendingSeek)
        assertEquals(listOf(SeekTo(sentenceIndex = 0, spokenOffset = 3)), engine.seeks)
        assertEquals(1, engine.starts.size)
        assertEquals(3, session.state.value.locator.charOffset())
    }

    @Test fun thePlayBarSkipsASentenceAndDoesNotStartSpeech() {
        val (session, engine) = session()
        session.restore(Locator.reflowStart().withResume(0, 0, text))
        session.skipSentence(forward = true, sentences = sentences, text = text)
        assertTrue(engine.starts.isEmpty())
        assertTrue(engine.seeks.isEmpty())
        assertEquals(1, session.state.value.locator.sentenceIndex())
        assertEquals(14, session.state.value.locator.charOffset())

        session.play(NarrationSource.PLAY_BUTTON, text, null)
        session.skipSentence(forward = true, sentences = sentences, text = text)
        session.skipSentence(forward = false, sentences = sentences, text = text)
        assertEquals(listOf(SeekTo(2), SeekTo(1)), engine.seeks)
        assertEquals(1, engine.starts.size)
        assertEquals(1, session.state.value.locator.sentenceIndex())
        assertEquals("spine/0.xhtml", session.state.value.locator.href)
    }

    @Test fun aLocatorRoundTripsThroughTheSession() {
        val migrated = LocatorMigration.fromLegacy(
            LegacyReadingPosition(2, 480, 120, 4, 2.5f),
            BookFormat.EPUB,
            maxScroll = 960,
        )
        val (session, _) = session()
        session.restore(migrated)
        val copy = Locator.parse(session.state.value.locator.json())
        assertEquals(migrated.withReaderLayout(ReaderLayout.SCROLL.name), copy)
        assertEquals(2, session.state.value.locator.chapterIndex())
        assertEquals(480, session.state.value.locator.scrollY())
        assertEquals(0.5, session.state.value.locator.progression)
        session.noteScroll(240, 960)
        assertEquals(0.25, session.state.value.locator.progression)
        assertEquals(240, session.state.value.locator.scrollY())
    }

    @Test fun continueReadingAloudDefaultsOffAndTheLayoutDefaultsToScroll() {
        val (session, _) = session()
        assertFalse(session.state.value.continueWhenTurning)
        assertEquals(ReaderLayout.SCROLL, session.state.value.layout)
        assertEquals(ReaderLayout.SCROLL, ReadingMode.opening(readsAsText = true, bookChoice = null, globalChoice = null))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(readsAsText = true, bookChoice = "PAGED", globalChoice = "SCROLL"))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(readsAsText = false, bookChoice = null, globalChoice = null))
        assertFalse(session.state.value.legacyReader)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
        assertFalse(ReaderGestures.VOLUME_KEYS_TURN_PAGES)
    }

    @Test fun aManualTurnDetachesAndPlayOrBackToVoiceRejoins() {
        val (session, engine) = session()
        session.restore(Locator.reflowStart())
        session.play(NarrationSource.PLAY_BUTTON, text, null)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
        session.turn(PageTurn.EDGE_TAP, nextPage(), text)
        assertEquals(ReaderSession.VoiceFollow.DETACHED, session.state.value.voiceFollow)
        assertEquals(1, engine.starts.size)
        session.rejoinVoice()
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
        assertEquals(1, engine.starts.size)
        session.turn(PageTurn.SWIPE, Locator.reflowStart(), text)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
        session.play(NarrationSource.PLAY_BUTTON, text, null)
        assertEquals(ReaderSession.VoiceFollow.FOLLOWING, session.state.value.voiceFollow)
    }

    @Test fun theFakeClockDrivesTheHighlightOffset() {
        val clock = ManualClock()
        val (session, _) = session(clock)
        assertEquals(0, session.highlightOffset(0, 1_000, 10))
        clock.advance(500)
        assertEquals(5, session.highlightOffset(0, 1_000, 10))
        clock.advance(5_000)
        assertEquals(9, session.highlightOffset(0, 1_000, 10))
    }

    @Test fun scrollModeRestartsAtTheSentenceNowOnScreen() {
        val chapter = "One sentence. Two sentence. Three sentence."
        val screen = Locator.reflow(href = "spine/0.xhtml", progression = 0.55)
        val (playing, engine) = session()
        playing.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.0).withResume(0, 0, chapter))
        playing.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        playing.setContinueWhenTurning(true)
        playing.turn(PageTurn.SWIPE, screen, chapter)
        val visible = VisibleSpeech.startOffset(chapter, 0.55, null)
        val index = VisibleSpeech.sentenceIndex(chapter, visible)
        assertEquals(1, index)
        assertEquals(listOf(SeekTo(index, 0, sourceChar = visible)), engine.seeks)
        assertEquals(0, engine.pauses)
        assertEquals(ReaderSession.Play.PLAYING, playing.state.value.play)
        assertEquals(visible, playing.state.value.locator.charOffset())

        val (stopped, stopEngine) = session()
        stopped.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.0))
        stopped.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        stopped.setContinueWhenTurning(false)
        stopped.turn(PageTurn.CHEVRON, screen, chapter)
        assertEquals(1, stopEngine.pauses)
        assertEquals(listOf(SeekTo(index, 0, sourceChar = visible)), stopEngine.seeks)
        assertEquals(ReaderSession.Play.PAUSED, stopped.state.value.play)
        assertEquals(visible, stopped.state.value.locator.charOffset())
        assertEquals(1, stopEngine.starts.size)
    }

    @Test fun playUsesTheArmedPageStartIncludingOffsetZero() {
        val chapter = "One sentence. Two sentence. Three sentence."
        val (session, engine) = session()
        val later = chapter.indexOf("Two")
        session.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.4).withResume(later, 1, chapter))
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        session.pause()
        session.turn(PageTurn.SWIPE, Locator.reflow(href = "spine/0.xhtml", progression = 0.9), chapter)
        session.armVisible(chapter, 0)
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        val played = engine.starts.last()
        assertTrue(played.startAtLocator)
        assertEquals(0, played.locator.charOffset())
        assertEquals(0, VisibleSpeech.sentenceIndex(chapter, played.locator.charOffset()))
    }

    @Test fun aWordTapBeatsALatePageStart() {
        val chapter = "One sentence. Two sentence. Three sentence."
        val (session, _) = session()
        session.restore(Locator.reflowStart().withResume(0, 0, chapter))
        session.turn(PageTurn.CHEVRON, Locator.reflow(href = "spine/0.xhtml", progression = 0.2), chapter)
        val token = session.visibleToken()
        session.tapWord(chapter, chapter.indexOf("Three"), "Chapter")
        val tapped = session.state.value.locator.charOffset()
        session.armVisible(chapter, 0, token)
        assertEquals(tapped, session.state.value.locator.charOffset())
        assertTrue(tapped > 0)
    }

    @Test fun aFixedPageTurnThenPlayStartsAtTheTopOfThatPage() {
        val (session, engine) = session()
        val first = Locator.fixed(pageIndex = 1, inPageOffset = 40, mediaType = "application/pdf")
        val next = Locator.fixed(pageIndex = 2, inPageOffset = 0, mediaType = "application/pdf")
        session.restore(first)
        session.play(NarrationSource.PLAY_BUTTON, "page", "Page 2")
        session.pause()
        session.turn(PageTurn.SWIPE, next, "page")
        assertTrue(session.pendingPageStart())
        session.play(NarrationSource.PLAY_BUTTON, "page", "Page 3")
        val played = engine.starts.last()
        assertTrue(played.startAtLocator)
        assertEquals(0, played.locator.charOffset())
        assertEquals(2, played.locator.pageIndex())
    }

    @Test fun continueAtTheEndOfAChapterStartsTheNextText() {
        val (session, engine) = session()
        val chapter = "One sentence. Two sentence."
        session.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.9).withResume(chapter.length - 2, 1, chapter))
        session.setContinueWhenTurning(true)
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Book")
        session.follow(
            NarrationSource.AUTO_FOLLOW,
            Locator.reflow(href = "spine/1.xhtml", progression = 0.0),
            "Next chapter starts here.",
            "Book",
        )
        val started = engine.starts.last()
        assertTrue(started.startAtLocator)
        assertEquals("spine/1.xhtml", started.locator.href)
        assertEquals(0, started.locator.charOffset())
        assertTrue(started.text.startsWith("Next chapter"))
        assertEquals(ReaderSession.Play.PLAYING, session.state.value.play)
    }

    @Test fun continueOnATurnDoesNotParkAtTheChapterOpening() {
        val chapter = "ePUB is an open standard. Later the page says presentation to your liking."
        val (session, engine) = session()
        session.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.4).withResume(40, 1, chapter))
        session.setContinueWhenTurning(true)
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Book")
        val before = engine.seeks.size
        session.turn(
            PageTurn.CHEVRON,
            Locator.reflow(href = "spine/0.xhtml", progression = null, highlight = "ePUB is an open standard"),
            chapter,
        )
        assertEquals(before, engine.seeks.size)
        assertEquals(ReaderSession.Play.PLAYING, session.state.value.play)
        assertEquals(null, VisibleSpeech.quoteForTurn(chapter, null, "ePUB is an open standard"))
    }

    @Test fun playAfterAPageTurnStartsAtTheVisibleSentence() {
        val chapter = "One sentence. Two sentence. Three sentence."
        val (session, engine) = session()
        session.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.0).withResume(0, 0, chapter))
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        assertFalse(engine.starts.single().startAtLocator)
        session.pause()
        session.setContinueWhenTurning(false)
        session.turn(PageTurn.SWIPE, Locator.reflow(href = "spine/0.xhtml", progression = 0.55), chapter)
        session.play(NarrationSource.PLAY_BUTTON, chapter, "Chapter")
        val visible = VisibleSpeech.startOffset(chapter, 0.55, null)
        val played = engine.starts.last()
        assertTrue(played.startAtLocator)
        assertEquals(visible, played.locator.charOffset())
        assertEquals(1, VisibleSpeech.sentenceIndex(chapter, visible))
        assertEquals(2, engine.starts.size)
    }

    @Test fun rapidSkipsStayInsideTheSentences() {
        val (session, _) = session()
        session.restore(Locator.reflowStart().withResume(0, 0, text))
        session.play(NarrationSource.PLAY_BUTTON, text, "Chapter")
        repeat(200) { step ->
            session.skipSentence(forward = step % 2 == 0, sentences, text)
            if (step % 9 == 0) {
                session.pause()
                session.play(NarrationSource.PLAY_BUTTON, text, "Chapter")
            }
        }
        assertTrue(session.state.value.locator.sentenceIndex() in sentences.indices)
    }
}
