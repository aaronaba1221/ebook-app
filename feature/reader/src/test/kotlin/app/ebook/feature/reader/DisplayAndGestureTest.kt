// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DisplayAndGestureTest {
    @Test fun iteratorPiecesKeepDisplayOffsets() {
        val pieces = listOf("Hello ", "world.", " Next line")
        val assembled = DisplayText.assemble(pieces)
        assertEquals("Hello world. Next line", assembled.text)
        val joined = DisplayText.assemble(listOf("Quadrille", "CHAPTER", "Wonderland", "by"))
        assertFalse(joined.text.contains("QuadrilleCHAPTER"))
        assertFalse(joined.text.contains("Wonderlandby"))
        assertTrue(joined.text.contains("Quadrille"))
        assertTrue(joined.text.contains("CHAPTER"))
        assertEquals(listOf(0 until 6, 6 until 12, 12 until 22), assembled.ranges)
        assertEquals(assembled.text.substring(assembled.ranges[1]), "world.")
    }

    @Test fun theClockPaintsASentenceTintAndALineBandOnThoseOffsets() {
        val text = "First line stays.\nSecond line moves."
        val assembled = DisplayText.assemble(listOf("First line stays.\n", "Second line moves."))
        assertEquals(text, assembled.text)
        val sentences = DisplayText.sentences(text)
        val plan = DecorationPlanner.plan(text, offset = 20, sentences = sentences, lineBand = true)
        val sentence = plan.single { it.kind == DecorationKind.SENTENCE }
        val line = plan.single { it.kind == DecorationKind.LINE }
        assertEquals("Second line moves.", text.substring(sentence.range))
        assertEquals("Second line moves.", text.substring(line.range))
        assertEquals(18, line.range.first)
    }

    @Test fun aTapDoesNotTurnThePageAndVolumeKeysDoNot() {
        assertFalse(ReaderGestures.TAP_TURNS_PAGE)
        assertFalse(ReaderGestures.VOLUME_KEYS_TURN_PAGES)
        assertEquals(ReaderLayout.PAGED, ReaderLayout.entries.first())
    }

    @Test fun aChapterSizedSpanPaintsOnlyTheCurrentWordAndLine() {
        val text = "First line stays.\nSecond line moves. Third stays too."
        val offset = text.indexOf("moves")
        val sentences = DisplayText.sentences(text)
        val plan = DecorationPlanner.plan(text, offset, sentences, lineBand = true, wordMark = true)
        val word = plan.single { it.kind == DecorationKind.WORD }
        val sentence = plan.single { it.kind == DecorationKind.SENTENCE }
        val line = plan.single { it.kind == DecorationKind.LINE }
        val wordText = text.substring(word.range)
        val sentenceText = text.substring(sentence.range)
        val lineText = text.substring(line.range)
        assertEquals("moves.", wordText)
        assertTrue(sentenceText.contains("moves."))
        assertTrue(lineText.contains("moves."))
        assertTrue(word.range.first >= sentence.range.first && word.range.last <= sentence.range.last)
        assertTrue(word.range.first >= line.range.first && word.range.last <= line.range.last)
        assertTrue(sentenceText.length < text.length)
        assertFalse(lineText.contains("\n"))
        val quote = DecorationPlanner.quote(text, 0 until text.length, word.range)
        assertEquals(wordText, quote?.highlight)
        assertTrue((quote?.highlight?.length ?: text.length) < text.length)
        assertFalse(quote?.highlight?.contains("First line") == true)
    }

    @Test fun everyDecorationStaysOnTheSpokenLine() {
        val pieces = listOf(
            "About\n",
            "This book explains Python.\n",
            "It has many lines.\n",
            "The end is here.",
        )
        val assembled = DisplayText.assemble(pieces)
        val text = assembled.text
        val offset = text.indexOf("explains")
        val sentences = DisplayText.sentences(text)
        val limit = assembled.ranges.first { offset in it }
        val plan = DecorationPlanner.plan(text, offset, sentences, lineBand = true, wordMark = true, limit = limit)
        assertTrue(plan.isNotEmpty())
        for (item in plan) {
            val painted = text.substring(item.range)
            assertFalse(painted.contains("About"), item.kind.name)
            assertFalse(painted.contains("The end"), item.kind.name)
            assertTrue(painted.length < text.length, item.kind.name)
            val quotes = assembled.ranges.mapNotNull { range ->
                val end = item.range.last + 1
                val spanEnd = range.last + 1
                if (range.first >= end || item.range.first >= spanEnd) null
                else DecorationPlanner.quote(text.substring(range), range, item.range)?.highlight
            }
            assertTrue(quotes.none { it.contains("About") || it.contains("many lines") || it == text })
            assertTrue(quotes.all { it.length < text.length })
        }
        val word = plan.single { it.kind == DecorationKind.WORD }
        val moved = DecorationPlanner.plan(
            text,
            text.indexOf("end"),
            sentences,
            lineBand = true,
            wordMark = true,
        ).single { it.kind == DecorationKind.WORD }
        assertEquals("explains", text.substring(word.range))
        assertEquals("end", text.substring(moved.range))
        assertNotEquals(word.range, moved.range)
    }

    @Test fun eachSpokenWordMapsToItsOwnMarkInsideTheSameLine() {
        val text = "About the book.\nThe second line is spoken now."
        val sentences = DisplayText.sentences(text)
        val second = text.indexOf("second")
        val spoken = text.indexOf("spoken")
        val firstWord = DecorationPlanner.plan(text, text.indexOf("About"), sentences, lineBand = true, wordMark = true)
        val atSecond = DecorationPlanner.plan(text, second, sentences, lineBand = true, wordMark = true)
        val atSpoken = DecorationPlanner.plan(text, spoken, sentences, lineBand = true, wordMark = true)
        assertEquals("About", text.substring(firstWord.single { it.kind == DecorationKind.WORD }.range))
        assertEquals("second", text.substring(atSecond.single { it.kind == DecorationKind.WORD }.range))
        assertEquals("spoken", text.substring(atSpoken.single { it.kind == DecorationKind.WORD }.range))
        val lineAtSecond = atSecond.single { it.kind == DecorationKind.LINE }.range
        val lineAtSpoken = atSpoken.single { it.kind == DecorationKind.LINE }.range
        assertEquals(lineAtSecond, lineAtSpoken)
        assertFalse(SpokenFollow.moveViewport(scrollMode = true, playing = true, previousLine = lineAtSecond, spokenLine = lineAtSpoken))
        assertFalse(SpokenFollow.moveViewport(scrollMode = true, playing = false, previousLine = lineAtSecond, spokenLine = lineAtSpoken))
        assertTrue(text.substring(lineAtSecond).contains("second"))
        assertFalse(text.substring(lineAtSecond).contains("About"))
    }

    @Test fun aTapOnAWordSeeksThatWordAndABlankTapDoesNot() {
        val chapter = "About the book. The second page says About the book again."
        val later = chapter.lastIndexOf("About")
        val atLater = WordTap.offsetInChapter(chapter, "About", 0, near = later)
        assertEquals(later, atLater)
        val early = WordTap.offsetInChapter(chapter, "second", 0, near = 0)
        assertEquals(chapter.indexOf("second"), early)
        assertEquals(null, WordTap.offsetInChapter(chapter, "   ", 0, near = 0))
        val word = PageTap.wordStart(
            listOf(app.ebook.core.formats.PageSpan(12, 18, 0.2f, 0.4f, 0.5f, 0.5f)),
            xFraction = 0.3f,
            yFraction = 0.45f,
        )
        assertEquals(12, word)
        assertEquals(null, PageTap.wordStart(
            listOf(app.ebook.core.formats.PageSpan(12, 18, 0.2f, 0.4f, 0.5f, 0.5f)),
            xFraction = 0.9f,
            yFraction = 0.9f,
        ))
        assertEquals(null, PageTap.wordStart(
            listOf(app.ebook.core.formats.PageSpan(12, 18, 0.2f, 0.4f, 0.5f, 0.5f)),
            xFraction = 0.41f,
            yFraction = 0.9f,
        ))
        assertEquals(null, PageTap.wordStart(
            listOf(app.ebook.core.formats.PageSpan(12, 18, 0.2f, 0.1f, 0.5f, 0.2f)),
            xFraction = 0.3f,
            yFraction = 0.85f,
        ))
        val script = WordTap.caretScript(12f, 40f)
        assertTrue(script.contains("var x = 12, y = 40"))
        assertTrue(script.contains("caretRangeFromPoint"))
        assertTrue(script.contains("caretPositionFromPoint"))
        assertTrue(script.contains("contentDocument"))
        assertTrue(script.contains("devicePixelRatio"))
        assertTrue(WordTap.firstVisibleScript().contains("createTreeWalker"))
        assertEquals("Later", WordTap.parseScriptResult("\"Later\""))
        val laterChapter = "Alpha the start. " + "middle ".repeat(40) + "the scrolled word sits here."
        val context = "the scrolled word"
        val at = WordTap.locate(laterChapter, context, context.indexOf("scrolled"), near = 0)
        assertEquals(laterChapter.indexOf("scrolled"), at)
        val hit = WordTap.parseTapHit("""{"w":"scrolled","c":"the scrolled word","i":4}""")
        assertEquals("scrolled", hit?.word)
        assertEquals(4, hit?.indexInContext)
    }

    @Test fun theTopVisibleWordBeatsTheChapterOpeningHighlight() {
        val chapter = "ePUB is an open standard. Later the presentation to your liking fills the page."
        val start = VisiblePage.start(
            chapter,
            progression = null,
            locatorHighlight = "ePUB is an open standard",
            visibleSnippet = "presentation to your liking",
        )
        assertEquals(chapter.indexOf("presentation"), start)
        val mid = "A long sentence about column, landscape mode and the words that follow it."
        assertEquals(mid.indexOf("landscape"), VisiblePage.start(mid, null, null, "landscape"))
        assertEquals(
            chapter.indexOf("Later"),
            VisiblePage.start(chapter, progression = null, locatorHighlight = null, visibleSnippet = "Later the presentation"),
        )
        assertEquals(0, VisiblePage.start(chapter, progression = null, locatorHighlight = null, visibleSnippet = null))
        assertFalse(PageStart.restart(playhead = 0, visibleStart = start, text = chapter, pageChanged = false))
        val script = WordTap.firstVisibleScript()
        assertTrue(script.contains("createTreeWalker"))
        assertTrue(script.contains("rect.left"))
        assertTrue(script.contains("getClientRects"))
        val tap = WordTap.caretScript(12f, 40f)
        assertTrue(tap.contains("x / dpr"))
        assertTrue(tap.contains("getClientRects"))
        val scroll = ViewportScroll.script(forward = true)
        assertTrue(scroll.contains("scrollTo"))
        assertTrue(scroll.contains("\"page\""))
        assertTrue(scroll.contains("\"chapter\""))
        assertTrue(ViewportScroll.script(forward = false).contains("y - step"))
        assertTrue(ViewportScroll.toEndScript().contains("scrollTo"))
        assertTrue(ViewportScroll.toEndScript().contains("\"end\""))
    }

    @Test fun playRestartsWhenThePageChangedEvenIfTheOffsetIsZero() {
        val chapter = "One sentence. Two sentence."
        assertTrue(PageStart.restart(playhead = 14, visibleStart = 0, text = chapter, pageChanged = true))
        assertTrue(PageStart.restart(playhead = 0, visibleStart = 0, text = chapter, pageChanged = true))
        assertFalse(PageStart.restart(playhead = 4, visibleStart = 0, text = chapter, pageChanged = false))
        assertFalse(PageStart.restart(playhead = 0, visibleStart = chapter.indexOf("Two"), text = chapter, pageChanged = false))
        assertTrue(PageStart.restart(playhead = 0, visibleStart = chapter.indexOf("Two"), text = chapter, pageChanged = true))
        val scrolled = "word ".repeat(400)
        assertFalse(PageStart.restart(playhead = 945, visibleStart = 646, text = scrolled, pageChanged = false))
        assertFalse(PageStart.restart(playhead = 100, visibleStart = 646, text = scrolled, pageChanged = false))
        assertTrue(PageStart.restart(playhead = 100, visibleStart = 646, text = scrolled, pageChanged = true))
        val repeated = "how early. " + "pad ".repeat(80) + "how many miles I've fallen by this time?"
        val place = WordTap.locate(repeated, "how many miles I've fallen", 0, near = repeated.length / 2)
        assertEquals(repeated.indexOf("how many"), place)
        assertEquals(null, WordTap.locate(repeated, "how", 0, near = repeated.length / 2))
        val second = repeated.lastIndexOf("how")
        val json = """{"w":"how","c":"how","i":0,"n":$second,"t":${repeated.length}}"""
        assertEquals(second, WordTap.resolve(repeated, json)?.second)
        val top = app.ebook.core.formats.PageSpan(0, 5, 0.1f, 0.05f, 0.4f, 0.08f)
        val low = app.ebook.core.formats.PageSpan(80, 88, 0.1f, 0.80f, 0.4f, 0.84f)
        assertEquals(0, PageTap.wordStart(listOf(top, low), 0.2f, 0.06f))
        assertEquals(80, PageTap.wordStart(listOf(top, low), 0.2f, 0.82f))
        assertEquals(null, PageTap.wordStart(listOf(top, low), 0.2f, 0.5f))
        val line = app.ebook.core.formats.PageSpan(0, 11, 0.1f, 0.2f, 0.9f, 0.28f)
        val tapped = PageTap.wordOnLine("Hello there", listOf(line), 0.2f, 0.24f)
        assertEquals(0, tapped)
        val there = PageTap.wordOnLine("Hello there", listOf(line), 0.7f, 0.24f)
        assertEquals("Hello there".indexOf("there"), there)
        val page = app.ebook.core.formats.PdfGlyphLayout.layout(
            listOf(
                app.ebook.core.formats.PdfGlyphRun("Hello", 72f, 700f, 18f),
                app.ebook.core.formats.PdfGlyphRun("world", 160f, 700f, 18f),
            ),
            612f,
            792f,
        )
        assertTrue(page.words.size >= 2)
        val hello = page.words.first { page.text.substring(it.start, it.end).startsWith("Hello") }
        val midX = (hello.left + hello.right) / 2f
        val midY = (hello.top + hello.bottom) / 2f
        val hit = PageTap.wordStart(page.words, midX, midY)
        assertEquals(hello.start, hit)
        val painted = page.words.first { it.start == hit }
        assertEquals(hello.left, painted.left)
        assertEquals(hello.top, painted.top)
        assertEquals(hello.right, painted.right)
        assertEquals(hello.bottom, painted.bottom)
    }

    @Test fun aPageLocalIndexIsNotTheChapterStart() {
        val chapter = "Chapter III. " + "word ".repeat(400) + "What a curious feeling."
        val pageLocal = VisiblePlace.offset(chapter, docIndex = 0, docTotal = 40, progression = 0.9, highlight = "What")
        val absolute = (0.9 * chapter.length).toInt()
        assertTrue((pageLocal ?: 0) > chapter.length / 2, "offset=$pageLocal near=$absolute")
        val header = "CHAPTER " + "word ".repeat(500)
        val kept = VisiblePlace.offset(header, docIndex = 0, docTotal = 12, progression = 0.5, highlight = "CHAPTER")
        assertTrue((kept ?: 0) > 100, "offset=$kept")
        val trusted = VisiblePlace.offset(chapter, docIndex = chapter.indexOf("What"), docTotal = chapter.length, progression = 0.1, highlight = "What")
        assertEquals(chapter.indexOf("What"), trusted)
    }

    @Test fun aTapUsesTheFittedImageNotTheView() {
        val frame = PageTap.frame(2000f, 2625f, 1045, 1600, topInset = 0f)
        assertTrue(frame != null)
        assertTrue(frame!!.height < 2625f || frame.width < 2000f)
        val fractions = PageTap.fractions(
            tapX = frame.left + frame.width / 2f,
            tapY = frame.top + frame.height * 0.5f,
            boxWidth = 2000f,
            imageWidth = 1045,
            imageHeight = 1600,
            zoom = 1f,
            panX = 0f,
            panY = 0f,
            viewHeight = 2625f,
        )
        assertEquals(0.5f, fractions?.first ?: -1f, 0.02f)
        assertEquals(0.5f, fractions?.second ?: -1f, 0.02f)
        assertEquals(
            null,
            PageTap.wordStart(listOf(app.ebook.core.formats.PageSpan(0, 4, 0.2f, 0.2f, 0.99f, 0.3f)), 0.96f, 0.25f),
        )
    }

    @Test fun scrollModeFollowsTheSpokenLineAndPagedModeDoesNot() {
        val first = 0 until 6
        val second = 7 until 20
        assertTrue(SpokenFollow.moveViewport(scrollMode = true, playing = true, previousLine = first, spokenLine = second))
        assertFalse(SpokenFollow.moveViewport(scrollMode = false, playing = true, previousLine = first, spokenLine = second))
        assertTrue(OffPageSpeech.pause(continueReading = false, paged = true, placement = "off"))
        assertFalse(OffPageSpeech.pause(continueReading = true, paged = true, placement = "off"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = true, placement = "on"))
        assertFalse(OffPageSpeech.pause(continueReading = false, paged = false, placement = "off"))
        assertFalse(SpokenFollow.moveViewport(scrollMode = true, playing = true, previousLine = second, spokenLine = second))
    }
}
