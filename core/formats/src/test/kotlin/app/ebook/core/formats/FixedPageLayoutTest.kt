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

    private fun box(left: Float, top: Float, right: Float, bottom: Float) =
        PageSpan(0, 0, left, top, right, bottom)
}
