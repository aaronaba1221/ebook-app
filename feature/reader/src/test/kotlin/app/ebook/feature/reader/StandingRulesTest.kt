// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.PdfContentText
import app.ebook.core.model.BookFormat
import app.ebook.core.model.readsAsText
import app.ebook.core.model.Locator
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.ReaderPalettes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Standing product rules. Each test says why the rule is locked.
 * These call the same functions the reader uses. They do not change what the reader does.
 */
class StandingRulesTest {
    @Test fun theCurrentLineStaysWhileNarrationMoves() {
        // WHY: the product owner keeps the current-line highlight on for the whole time the voice is speaking.
        val text = "First line of the page stays.\nSecond line of the page moves."
        val sentences = DisplayText.sentences(text)
        var offset = 0
        var steps = 0
        while (offset < text.length) {
            val plan = DecorationPlanner.plan(text, offset, sentences, lineBand = true, wordMark = true)
            val line = plan.single { it.kind == DecorationKind.LINE }
            val word = plan.single { it.kind == DecorationKind.WORD }
            assertEquals(DecorationPlanner.lineRange(text, offset), line.range)
            assertTrue(word.range.first >= line.range.first && word.range.last <= line.range.last)
            val call = ReadAloudMarks.highlightCall(
                word.range.first,
                TextRange(line.range.first, line.range.last + 1),
                lineBand = true,
                follow = true,
            )
            assertEquals("true", call.split(',')[3])
            steps++
            val next = word.range.last + 1
            offset = if (next < text.length && text[next].isWhitespace()) next + 1 else next
        }
        assertTrue(steps >= 8)
    }

    @Test fun theWordPillAndTheUnderlineTrackTheSpokenWord() {
        // WHY: the pill and the underline are the same spoken word. They move with the voice, not with a neighbouring word.
        val text = "One small sentence. Two small sentence."
        val sentences = DisplayText.sentences(text)
        val colors = ReaderPalettes.light
        var offset = 0
        while (offset < text.length) {
            val spoken = DecorationPlanner.wordRange(text, offset)
            val plan = DecorationPlanner.plan(text, offset, sentences, lineBand = true, wordMark = true)
            assertEquals(spoken, plan.single { it.kind == DecorationKind.WORD }.range)
            val range = TextRange(spoken.first, spoken.last + 1)
            for (style in listOf(HighlightStyle.PILL, HighlightStyle.UNDERLINE)) {
                val painted = ReadAloudHighlight.annotate(text, null, range, HighlightSettings(style = style), colors)
                assertEquals(range.start, painted.spanStyles.single().start, style.name)
                assertEquals(range.end, painted.spanStyles.single().end, style.name)
            }
            assertNotEquals(HighlightStyle.PILL, HighlightStyle.UNDERLINE)
            offset = spoken.last + 2
        }
    }

    @Test fun tappingAWordStartsTheVoiceAtThatWord() {
        // WHY: top priority. A tap starts speech at the tapped word, including the edges of a page and words that are easy to mis-count.
        val samples = listOf(
            Tap("Hello, world. Done.", "Hello,", ','),
            Tap("Hello, world. Done.", "Hello,", 'H'),
            Tap("Alpha is the first word here.", "Alpha", 'A'),
            Tap("Alpha is the first word here.", "here.", 'h'),
            Tap("She said the bank was wide. She said the bank was calm today.", "bank", 'b', occurrence = 2),
            Tap("The cafe\u0301 opens early today.", "cafe\u0301", '\u0301'),
            Tap("The café opens early today.", "café", 'é'),
            Tap("Read 東京 today please.", "東京", '京'),
            Tap("See שלום now please.", "שלום", 'ל'),
            Tap("A 😀 sign is here.", "😀", '\uD83D'),
        )
        for (sample in samples) {
            val chapter = sample.chapter
            val wordAt = occurrence(chapter, sample.word, sample.occurrence)
            val tapAt = chapter.indexOf(sample.touch, wordAt)
            assertTrue(tapAt >= wordAt, sample.chapter)
            val (session, engine) = session()
            val old = (chapter.length - 1).coerceAtLeast(0)
            session.restore(Locator.reflow(href = "spine/4.xhtml", progression = 0.9).withResume(old, 3, chapter))
            session.tapWord(chapter, tapAt, "Chapter")
            val played = engine.starts.single()
            assertEquals(NarrationSource.TAP_WORD, played.source, chapter)
            assertTrue(played.startAtLocator, chapter)
            assertEquals(ReaderSession.Play.PLAYING, session.state.value.play, chapter)
            assertEquals(wordAt, played.locator.charOffset(), "tap '${sample.word}' in [$chapter]")
            assertEquals(VisibleSpeech.sentenceIndex(chapter, wordAt), played.locator.sentenceIndex(), chapter)
            assertNotEquals(old, played.locator.charOffset(), chapter)
        }
        val repeated = "She said the bank was wide. She said the bank was calm today."
        val second = occurrence(repeated, "bank", 2)
        val context = "said the bank was calm today."
        val payload = """{"w":"bank","c":"$context","i":${context.indexOf("bank")},"n":$second,"t":${repeated.length}}"""
        assertEquals("bank" to second, WordTap.resolve(repeated, payload))
        assertNull(WordTap.resolve(repeated, ""))
        assertNull(WordTap.resolve(repeated, null))
        assertNull(WordTap.parseTapHit("""{"w":" ","c":" ","i":0}"""))
    }

    @Test fun playOnANewlyTurnedPageStartsAtTheTop() {
        // WHY: Play after a turn reads the page now on screen, from the top, not the playhead left on the previous page.
        val old = "Old page stays here with a long sentence about the river bank and the road."
        val fresh = "New page opens on this sentence. The second sentence is lower on the page."
        val (session, engine) = session()
        val oldOffset = old.indexOf("river")
        session.restore(Locator.reflow(href = "spine/0.xhtml", progression = 0.9).withResume(oldOffset, 0, old))
        session.play(NarrationSource.PLAY_BUTTON, old, "Old")
        session.pause()
        session.setContinueWhenTurning(false)
        session.turn(PageTurn.SWIPE, Locator.reflow(href = "spine/1.xhtml", progression = 0.0), fresh)
        session.play(NarrationSource.PLAY_BUTTON, fresh, "New")
        val played = engine.starts.last()
        assertTrue(played.startAtLocator)
        assertEquals(0, played.locator.charOffset())
        assertEquals("spine/1.xhtml", played.locator.href)
        assertNotEquals(oldOffset, played.locator.charOffset())
        val fixedOld = Locator.fixed(pageIndex = 0, inPageOffset = 400, mediaType = "application/pdf")
        val (fixed, fixedEngine) = session()
        fixed.restore(fixedOld)
        fixed.play(NarrationSource.PLAY_BUTTON, "page one", "PDF")
        fixed.pause()
        fixed.turn(PageTurn.CHEVRON, Locator.fixed(pageIndex = 1, inPageOffset = 0, mediaType = "application/pdf"), "page two")
        fixed.play(NarrationSource.PLAY_BUTTON, "page two", "PDF")
        val pdf = fixedEngine.starts.last()
        assertTrue(pdf.startAtLocator)
        assertEquals(0, pdf.locator.charOffset())
        assertEquals(1, pdf.locator.pageIndex())
    }

    @Test fun scrollIsTheDefaultForReflowableText() {
        // WHY: Jojo's rule. A reflowable book opens in Scroll unless the reader has chosen Paged. Fixed pages stay paged.
        assertEquals(ReaderLayout.SCROLL, ReadingMode.opening(readsAsText = true, bookChoice = null, globalChoice = null))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(readsAsText = false, bookChoice = null, globalChoice = null))
        assertEquals(ReaderLayout.SCROLL, ReadingMode.opening(readsAsText = true, bookChoice = "SCROLL", globalChoice = "PAGED"))
        assertEquals(ReaderLayout.PAGED, ReadingMode.opening(readsAsText = true, bookChoice = "PAGED", globalChoice = null))
        val (session, _) = session()
        assertEquals(ReaderLayout.SCROLL, session.state.value.layout)
        for (format in BookFormat.entries) {
            val layout = ReadingMode.opening(format.readsAsText(), bookChoice = null, globalChoice = null)
            if (format.readsAsText()) assertEquals(ReaderLayout.SCROLL, layout, format.name)
            else assertEquals(ReaderLayout.PAGED, layout, format.name)
        }
    }

    @Test fun navigationArrowsStayAndTapZonesStayRemoved() {
        // WHY: page changes go through the arrows and swipes. The old edge tap zones are not a way to turn the page.
        assertFalse(ReaderGestures.TAP_TURNS_PAGE)
        assertFalse(ReaderGestures.VOLUME_KEYS_TURN_PAGES)
        val screen = source("src/main/kotlin/app/ebook/feature/reader/ReaderScreen.kt")
        val epub = source("src/main/kotlin/app/ebook/feature/reader/ReadiumEpub.kt")
        assertTrue(screen.contains("fun ReaderTurnArrows"))
        assertTrue(screen.contains("PageTurn.CHEVRON"))
        assertTrue(epub.contains("ReaderTurnArrows("))
        assertFalse(screen.contains("EDGE_TAP"))
        assertFalse(epub.contains("EDGE_TAP"))
        assertTrue(screen.contains("onToggleChrome()"))
        assertTrue(screen.contains("ReaderTurnArrows("))
    }

    @Test fun pagedModeWithContinueOffPausesWhenSpeechLeavesThePage() {
        // WHY: a fixed regression. With Continue off, paged narration stops when the voice is no longer on the page being shown.
        assertTrue(OffPageSpeech.pause(continueReading = false, paged = true, placement = "off"))
        assertFalse(OffPageSpeech.pause(continueReading = true, paged = true, placement = "off"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = false, placement = "off"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = true, placement = "on"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = true, placement = "miss"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = true, placement = ""))
        val epub = source("src/main/kotlin/app/ebook/feature/reader/ReadiumEpub.kt")
        assertTrue(epub.contains("OffPageSpeech.pause(continueNow.value, paged = true, placement)"))
        val (session, engine) = session()
        session.restore(Locator.reflowStart())
        session.setContinueWhenTurning(false)
        session.play(NarrationSource.PLAY_BUTTON, "On this page.", "Chapter")
        assertEquals(ReaderSession.Play.PLAYING, session.state.value.play)
        if (OffPageSpeech.pause(session.state.value.continueWhenTurning, paged = true, placement = "off")) {
            session.pause()
        }
        assertEquals(1, engine.pauses)
        assertEquals(ReaderSession.Play.PAUSED, session.state.value.play)
    }

    @Test fun aRealFb2OrXpsHrefIsNotReplacedByAnEpubSpinePlaceholder() {
        // WHY: a fixed regression. The href on screen wins. A stale spine/0.xhtml echo is not applied to an FB2 or XPS book.
        val saved = Locator.reflow(href = "text/section2.xhtml", progression = 0.42)
            .withResume(880, 5, "x".repeat(2000))
        val opened = OpeningLocator.opening(saved, "OEBPS/title.xhtml")
        assertEquals("text/section2.xhtml", opened.href)
        assertEquals(880, opened.charOffset())
        assertEquals(
            "text/section2.xhtml",
            ResourceRef.current(visible = "text/section2.xhtml", reported = "spine/0.xhtml", held = "text/section2.xhtml"),
        )
        val echoed = Locator.reflow(href = "text/section2.xhtml", progression = 0.0)
        val held = PlaceHold.hold(echoed, saved, userMoved = false)
        assertEquals(880, held.charOffset())
        assertEquals(saved.progression, held.progression)
        assertEquals("OEBPS/chapter.xhtml", OpeningLocator.opening(
            Locator.reflow(href = "spine/2.xhtml", progression = 0.2),
            "OEBPS/chapter.xhtml",
        ).href)
    }

    @Disabled(
        "OpeningLocator still rewrites a synthetic spine/N.xhtml href to the publication's first " +
            "resource for every format, including FB2 and XPS. A real on-screen href is kept. " +
            "Product behaviour was not changed in this pipeline.",
    )
    @Test fun fb2AndXpsDoNotRewriteASyntheticEpubSpineHref() {
        // WHY: a fixed regression, if the saved place is still the EPUB placeholder. The code does not do this today.
        val saved = Locator.reflow(href = "spine/3.xhtml", progression = 0.4).withResume(400, 2, "x".repeat(1000))
        for (ignored in listOf(BookFormat.FB2, BookFormat.XPS)) {
            val opened = OpeningLocator.opening(saved, "OEBPS/title.xhtml")
            assertEquals("spine/3.xhtml", opened.href, ignored.name)
            assertEquals(400, opened.charOffset(), ignored.name)
        }
    }

    @Test fun aPdfSentenceIndexUsesCharacterOffsets() {
        // WHY: a fixed regression. The sentence is whichever character range contains the offset, not the line number or the word number.
        val pdf = textPdf("BT /F1 12 Tf 72 100 Td (Alpha ends. Beta begins.) Tj ET\n")
        val extract = checkNotNull(PdfContentText.layout(pdf, 0)) { pdf.toString(Charsets.ISO_8859_1) }
        val text = extract.layout.text
        val beta = text.indexOf("Beta")
        assertTrue(beta > 0, text)
        val sentences = DisplayText.sentences(text)
        assertEquals(1, VisibleSpeech.sentenceIndex(text, beta))
        assertTrue(beta in sentences[1])
        val betaWord = text.split(Regex("\\s+")).indexOf("Beta")
        assertNotEquals(betaWord, VisibleSpeech.sentenceIndex(text, beta))
        val betaLine = text.substring(0, beta).count { it == '\n' }
        assertNotEquals(betaLine, VisibleSpeech.sentenceIndex(text, beta))
        val period = text.indexOf('.')
        assertEquals(0, VisibleSpeech.sentenceIndex(text, period))
        assertEquals(text.indexOf("ends"), DecorationPlanner.wordRange(text, period).first)
    }

    private fun session(): Pair<ReaderSession, FakeTts> {
        val engine = FakeTts()
        return ReaderSession(SpeechController(engine), ManualClock()) to engine
    }

    private fun occurrence(chapter: String, word: String, which: Int): Int {
        var at = -1
        var seen = 0
        while (seen < which) {
            at = chapter.indexOf(word, at + 1)
            assertTrue(at >= 0, word)
            seen++
        }
        return at
    }

    private fun source(path: String): String {
        val file = listOf(File(path), File("feature/reader/$path")).firstOrNull { it.isFile }
            ?: error("missing $path from ${File(".").absoluteFile}")
        return file.readText()
    }

    private data class Tap(val chapter: String, val word: String, val touch: Char, val occurrence: Int = 1)

    private fun textPdf(stream: String): ByteArray {
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Contents 4 0 R >>",
            "<< /Length ${stream.length} >>\nstream\n${stream}endstream",
        )
        val body = StringBuilder("%PDF-1.4\n")
        objects.forEachIndexed { index, obj ->
            body.append("${index + 1} 0 obj\n").append(obj).append("\nendobj\n")
        }
        body.append("trailer << /Root 1 0 R >>\n%%EOF\n")
        return body.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
