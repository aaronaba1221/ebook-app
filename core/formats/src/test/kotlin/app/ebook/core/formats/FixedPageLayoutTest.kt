// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FixedPageLayoutTest {
    @Test fun charBoxesGroupIntoWordsAndTheLineOfTheOffset() {
        val text = "Alpha beta\nGamma"
        val boxes = listOf(
            box(0.1f, 0.1f, 0.2f, 0.2f),
            box(0.2f, 0.1f, 0.3f, 0.2f),
            box(0.3f, 0.1f, 0.4f, 0.2f),
            box(0.4f, 0.1f, 0.5f, 0.2f),
            box(0.5f, 0.1f, 0.6f, 0.2f),
            null,
            box(0.1f, 0.1f, 0.2f, 0.2f),
            box(0.2f, 0.1f, 0.3f, 0.2f),
            box(0.3f, 0.1f, 0.4f, 0.2f),
            box(0.4f, 0.1f, 0.5f, 0.2f),
            null,
            box(0.1f, 0.4f, 0.2f, 0.5f),
            box(0.2f, 0.4f, 0.3f, 0.5f),
            box(0.3f, 0.4f, 0.4f, 0.5f),
            box(0.4f, 0.4f, 0.5f, 0.5f),
            box(0.5f, 0.4f, 0.6f, 0.5f),
        )
        val layout = PageLayout.fromCharBoxes(text, boxes)
        assertEquals(2, layout.lines.size)
        assertEquals(3, layout.words.size)
        val gamma = text.indexOf("Gamma")
        val bands = layout.bands(gamma, listOf(0 until text.indexOf('\n'), gamma until text.length))
        assertEquals(1, bands.sentence.size)
        assertEquals("Gamma", text.substring(bands.sentence.single().start, bands.sentence.single().end))
        assertTrue(bands.line!!.top > 0.3f)
        val round = PageLayout.decode(layout.text, layout.encodeBoxes())
        assertEquals(layout.words.size, round.words.size)
        assertEquals(layout.lines.size, round.lines.size)
        assertEquals(layout.lines[1].top, round.lines[1].top, 0.0001f)
    }

    @Test fun aLineRunKeepsItsOwnRectangle() {
        val line = PageSpan(0, 0, 0.1f, 0.2f, 0.9f, 0.3f)
        val layout = PageLayout.fromLineRuns(listOf("Hello there." to line))
        val bands = layout.bands(layout.text.indexOf("there"), listOf(0 until layout.text.length))
        assertEquals(0.2f, bands.line!!.top, 0.0001f)
        assertEquals(0.9f, bands.line.right, 0.0001f)
        assertEquals(2, bands.sentence.size)
        assertTrue(bands.sentence[0].right < bands.sentence[1].right)
    }

    @Test fun lineRectsFollowReadingOrderInsteadOfThePdfOrigin() {
        val down = listOf(
            RawRect(10f, 20f, 90f, 40f),
            RawRect(10f, 50f, 90f, 70f),
        )
        val topDown = PageLayout.placeLines("Hello there\nNext line", down, 100f, 200f)
        assertTrue(topDown.lines[0].top < topDown.lines[1].top)
        assertEquals(topDown.text.indexOf("Hello"), topDown.words.first().start)
        val up = listOf(
            RawRect(10f, 180f, 90f, 160f),
            RawRect(10f, 140f, 90f, 120f),
        )
        val topUp = PageLayout.placeLines("Hello there\nNext line", up, 100f, 200f)
        assertTrue(topUp.lines[0].top < topUp.lines[1].top)
        assertTrue(topUp.lines[0].top < 0.2f)
        val hello = topUp.words.first { topUp.text.substring(it.start, it.end) == "Hello" }
        val next = topUp.words.first { topUp.text.substring(it.start, it.end) == "Next" }
        assertTrue(hello.top < next.top)
    }

    @Test fun glyphRunsAreReadTopToBottomAndTheTapBoxIsThatWord() {
        val layout = PdfGlyphLayout.layout(
            listOf(
                PdfGlyphRun("bottom", left = 72f, baseline = 80f, fontSize = 12f),
                PdfGlyphRun("There", left = 72f, baseline = 700f, fontSize = 12f),
                PdfGlyphRun("was", left = 140f, baseline = 700f, fontSize = 12f),
                PdfGlyphRun("Right", left = 360f, baseline = 700f, fontSize = 12f),
                PdfGlyphRun("again", left = 72f, baseline = 680f, fontSize = 12f),
                PdfGlyphRun("side", left = 360f, baseline = 680f, fontSize = 12f),
            ),
            pageWidth = 612f,
            pageHeight = 792f,
            yUp = true,
        )
        assertTrue(layout.text.startsWith("There"), layout.text)
        val there = layout.words.first { layout.text.substring(it.start, it.end) == "There" }
        val was = layout.words.first { layout.text.substring(it.start, it.end) == "was" }
        val again = layout.words.first { layout.text.substring(it.start, it.end) == "again" }
        val right = layout.words.first { layout.text.substring(it.start, it.end) == "Right" }
        assertEquals(0, there.start)
        assertEquals(layout.text.indexOf("was"), was.start)
        assertTrue(again.start < right.start, "left column before the right column: ${layout.text}")
        assertTrue(was.left >= there.right - 0.01f)
        assertTrue(was.left < there.right + 0.08f)
        val midX = (there.left + there.right) / 2f
        val midY = (there.top + there.bottom) / 2f
        assertTrue(midX in there.left..there.right && midY in there.top..there.bottom)
    }

    @Test fun aMastheadDoesNotHideTheGutterInTheRowsBelowIt() {
        val words = ArrayList<Pair<String, PageSpan>>()
        words += "UNITY" to PageSpan(0, 0, 0.05f, 0.02f, 0.92f, 0.08f)
        repeat(6) { row ->
            val y = 0.16f + row * 0.08f
            words += "L$row" to PageSpan(0, 0, 0.06f, y, 0.42f, y + 0.035f)
            words += "R$row" to PageSpan(0, 0, 0.56f, y, 0.92f, y + 0.035f)
        }
        val layout = PageLayout.fromVisualWords(words)
        assertTrue(layout.text.startsWith("UNITY"), layout.text)
        val leftTop = layout.text.indexOf("L0")
        val leftBottom = layout.text.indexOf("L5")
        val rightTop = layout.text.indexOf("R0")
        val rightBottom = layout.text.indexOf("R5")
        assertTrue(
            leftTop < leftBottom && leftBottom < rightTop && rightTop < rightBottom,
            layout.text,
        )
        val rightTopBox = layout.words.first { layout.text.substring(it.start, it.end) == "R0" }
        val rightBottomBox = layout.words.first { layout.text.substring(it.start, it.end) == "R5" }
        assertTrue(rightTopBox.top < rightBottomBox.top)
        assertTrue(rightTopBox.left > 0.5f && rightBottomBox.left > 0.5f)
    }

    @Test fun aGutterSplitsColumnsBeforeLinesAreBuilt() {
        val words = ArrayList<Pair<String, PageSpan>>()
        repeat(8) { row ->
            val y = 0.2f + row * 0.08f
            words += "L$row" to PageSpan(0, 0, 0.08f, y, 0.40f, y + 0.04f)
            words += "R$row" to PageSpan(0, 0, 0.58f, y, 0.90f, y + 0.04f)
        }
        val gutter = PageLayout.columnGutter(words.map { it.second })
        assertTrue(gutter != null && gutter > 0.4f && gutter < 0.6f, "gutter=$gutter")
        val layout = PageLayout.fromVisualWords(words)
        val left = layout.text.indexOf("L0")
        val right = layout.text.indexOf("R0")
        val leftBottom = layout.text.indexOf("L7")
        assertTrue(left in 0 until leftBottom && leftBottom < right, layout.text)
        val leftBox = layout.words.first { layout.text.substring(it.start, it.end) == "L7" }
        val rightBox = layout.words.first { layout.text.substring(it.start, it.end) == "R0" }
        assertTrue(leftBox.right < 0.5f && rightBox.left > 0.5f)
    }

    @Test fun mirroredPdfBoxesFlipBackWhenTheInkIsAtTheTop() {
        val title = PageSpan(0, 5, 0.2f, 0.82f, 0.6f, 0.90f)
        val later = PageSpan(20, 28, 0.2f, 0.10f, 0.6f, 0.16f)
        val layout = PageLayout("Title later.", listOf(title, later), emptyList())
        val fixed = PageLayout.uprightAgainstTopInk(layout, inkTop = 0.08f)
        assertTrue(fixed.words.first().top < 0.2f)
        assertTrue(fixed.words.last().top > 0.7f)
    }

    @Test fun oneWordListPutsTheLeftColumnBeforeTheRightAndATapHitsThatWord() {
        val layout = PageLayout.fromVisualWords(
            listOf(
                "UNITY" to PageSpan(0, 0, 0.05f, 0.02f, 0.9f, 0.08f),
                "Plans" to PageSpan(0, 0, 0.06f, 0.55f, 0.28f, 0.60f),
                "could" to PageSpan(0, 0, 0.30f, 0.55f, 0.42f, 0.60f),
                "people" to PageSpan(0, 0, 0.55f, 0.20f, 0.75f, 0.25f),
            ),
        )
        assertTrue(layout.text.startsWith("UNITY"), layout.text)
        val plans = layout.text.indexOf("Plans")
        val people = layout.text.indexOf("people")
        assertTrue(plans in 0 until people, layout.text)
        val box = layout.words.first { it.start == plans }
        val hit = plans
        assertEquals(hit, box.start)
        assertTrue(box.left < 0.2f && box.top > 0.4f)
        assertTrue(layout.words.first { it.start == people }.left > 0.5f)
    }

    @Test fun aTextPageGlyphRunBecomesAWordATapCanHit() {
        val layout = PdfGlyphLayout.layout(
            listOf(
                PdfGlyphRun("Hello", left = 72f, baseline = 700f, fontSize = 18f),
                PdfGlyphRun("world", left = 150f, baseline = 700f, fontSize = 18f),
            ),
            pageWidth = 612f,
            pageHeight = 792f,
        )
        assertTrue(layout.words.size >= 2, "boxes=${layout.words.size}")
        val hello = layout.words.first { layout.text.substring(it.start, it.end).startsWith("Hello") }
        assertTrue(hello.top < hello.bottom)
        assertTrue(hello.left >= 0f && hello.right <= 1f)
        val fromMatrix = PdfGlyphLayout.runFromMatrix("Hello", floatArrayOf(18f, 0f, 72f, 0f, 18f, 700f, 0f, 0f, 1f), 18f)
        assertEquals(72f, fromMatrix?.left)
        assertEquals(700f, fromMatrix?.baseline)
    }

    @Test fun pointSizedBoxesBecomePageFractionsATapCanHit() {
        val points = PageLayout(
            "Hello there",
            listOf(PageSpan(0, 5, 72f, 100f, 140f, 112f)),
            listOf(PageSpan(0, 11, 72f, 100f, 200f, 112f)),
        )
        val fitted = PageLayout.fitFractions(points)
        val word = fitted.words.single { fitted.text.substring(it.start, it.end) == "Hello" }
        assertTrue(word.left in 0f..1f && word.top in 0f..1f)
        assertTrue(word.right > word.left)
        assertTrue(word.bottom - word.top < 0.2f)
    }

    @Test fun pdfUserSpaceFlipsTheVerticalAxis() {
        val span = PageLayout.pdfUserBox(
            left = 10f,
            right = 30f,
            bottom = 180f,
            top = 190f,
            pageWidth = 100f,
            pageHeight = 200f,
        )!!
        assertEquals(0.10f, span.left, 0.0001f)
        assertEquals(0.05f, span.top, 0.0001f)
        assertEquals(0.10f, span.bottom, 0.0001f)
    }

    @Test fun djvuHiddenTextBecomesLines() {
        val sexpr = """
            (page 0 0 1000 2000
              (line 100 1800 800 1900
                (word 100 1800 300 1900 "Hello")
                (word 320 1800 600 1900 "there"))
              (line 100 1600 400 1700
                (word 100 1600 400 1700 "Next")))
        """.trimIndent()
        val layout = DjvuHiddenText.parse(sexpr)
        assertEquals("Hello there\nNext", layout.text)
        assertEquals(2, layout.lines.size)
        assertTrue(layout.lines[0].top < layout.lines[1].top)
        val bands = layout.bands(layout.text.indexOf("Next"), listOf(0 until layout.text.indexOf('\n'), layout.text.indexOf("Next") until layout.text.length))
        assertEquals("Next", layout.text.substring(bands.sentence.single().start, bands.sentence.single().end))
    }

    @Test fun aLineEndHyphenKeepsTheHyphenIndexAndDropsTheBreak() {
        val raw = "Presi-\ndent"
        val indexed = EmbeddedTextIndex.clean(raw)
        assertEquals("Presi\u00ADdent", indexed.text)
        assertEquals(raw.indexOf('-'), indexed.rawIndex[indexed.text.indexOf('\u00AD')])
        assertEquals(raw.lastIndex, indexed.rawIndex.last())
    }

    @Test fun aliceBaselinesMatchTheRenderedPage() {
        // ReportLab user space on alice-ch1-text.pdf, 612×792.
        // "Alice" baseline 676, "White" baseline 604. Ascent is 0.72 em.
        val alice = PdfGlyphLayout.topFraction(baseline = 676f, fontSize = 10f, pageHeight = 792f)
        val white = PdfGlyphLayout.topFraction(baseline = 604f, fontSize = 10f, pageHeight = 792f)
        assertEquals(0.137f, alice, 0.008f)
        assertEquals(0.228f, white, 0.008f)
    }

    @Test fun linesSnapOntoInkBandsInOrderSkippingALeadingTitle() {
        val lines = listOf(
            PageSpan(0, 5, 0.1f, 0.10f, 0.8f, 0.12f),
            PageSpan(6, 11, 0.1f, 0.13f, 0.8f, 0.15f),
        )
        val layout = PageLayout("Alice\nWhite", emptyList(), lines)
        val bands = listOf(0.08f to 0.10f, 0.13f to 0.15f, 0.18f to 0.20f)
        val snapped = PageLayout.snapLinesToInk(layout, bands)
        assertEquals(0.13f, snapped.lines.minBy { it.start }.top, 0.001f)
        assertEquals(0.18f, snapped.lines.maxBy { it.start }.top, 0.001f)
    }

    @Test fun aConstantUpwardBiasSitsBackOnTheInk() {
        val high = PageLayout(
            "Alice",
            listOf(PageSpan(0, 5, 0.1f, 0.10f, 0.3f, 0.12f)),
            listOf(PageSpan(0, 5, 0.1f, 0.10f, 0.3f, 0.12f)),
        )
        val seated = PageLayout.anchorToInk(high, inkBottom = 0.15f)
        assertEquals(0.15f, seated.lines.single().bottom, 0.001f)
        val already = PageLayout.anchorToInk(high, inkBottom = 0.125f)
        assertEquals(0.12f, already.lines.single().bottom, 0.001f)
    }

    private fun box(left: Float, top: Float, right: Float, bottom: Float) =
        PageSpan(0, 0, left, top, right, bottom)
}
