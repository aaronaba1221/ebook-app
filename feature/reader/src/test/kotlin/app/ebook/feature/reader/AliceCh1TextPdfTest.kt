// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.PageSpan
import app.ebook.core.formats.PdfContentText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The free flavor maps taps through [PdfContentText], the same function the
 * reader calls. Page 0 of the ReportLab file, drawn at 1224×1584, is what the
 * tablet logs as `image=1224x1584`. The four points are the words on that page
 * in screen pixels: the bitmap fills a 1600-wide portrait screen and the image
 * top sits at y=197.
 */
class AliceCh1TextPdfTest {
    @Test fun aliceAndWhiteSitOnTheRenderedLinesAndATapHitsWhite() {
        val extract = checkNotNull(PdfContentText.layout(loadPdf(), 0))
        val layout = extract.layout
        assertEquals("0,0,612,792", extract.media)
        assertEquals("0,0,612,792", extract.crop)
        val alice = layout.words.first { layout.text.substring(it.start, it.end) == "Alice" }
        val white = layout.words.first { layout.text.substring(it.start, it.end) == "White" }
        assertTrue(alice.top in 0.137f..0.149f, "Alice top ${alice.top}")
        assertEquals(0.228f, white.top, 0.005f)
        assertEquals(568, layout.text.indexOf("White"), layout.text.take(90).replace('\n', '|'))
        assertEquals(568, white.start)
        assertEquals(967, word(layout.text, layout.words, "watch").start)
        assertEquals(1504, word(layout.text, layout.words, "tunnel").start)
        assertEquals(2032, word(layout.text, layout.words, "cupboards").start)
        val tap = PageTap.wordStart(layout.words, (white.left + white.right) / 2f, (white.top + white.bottom) / 2f)
        assertEquals(568, tap)
    }

    @Test fun tabletPointsOnThe1224BitmapHitThePdftotextOffsets() {
        val layout = checkNotNull(PdfContentText.layout(loadPdf(), 0)).layout
        val points = listOf(
            Triple(755f, 682f, 568),
            Triple(622f, 839f, 967),
            Triple(682f, 1090f, 1504),
            Triple(753f, 1312f, 2032),
        )
        for ((x, y, expected) in points) {
            val fractions = checkNotNull(
                PageTap.fractions(
                    tapX = x,
                    tapY = y,
                    boxWidth = 1600f,
                    imageWidth = 1224,
                    imageHeight = 1584,
                    zoom = 1f,
                    panX = 0f,
                    panY = 0f,
                    viewHeight = 2560f,
                    topInset = 197f,
                ),
            )
            val hit = PageTap.wordStart(layout.words, fractions.first, fractions.second)
            assertEquals(expected, hit, "tap $x,$y fx=${fractions.first} fy=${fractions.second}")
        }
    }

    @Test fun aCropOriginShiftsTheLineByAConstant() {
        val onMedia = checkNotNull(
            PdfContentText.mapBox(78f, 668.8f, 200f, 683.2f, floatArrayOf(0f, 0f, 612f, 792f), 0),
        )
        val cropped = checkNotNull(
            PdfContentText.mapBox(78f, 668.8f, 200f, 683.2f, floatArrayOf(0f, 36f, 612f, 792f), 0),
        )
        assertEquals(0.1374f, onMedia.top, 0.001f)
        assertTrue(cropped.top > onMedia.top + 0.005f, "crop top ${cropped.top} media ${onMedia.top}")
    }

    @Test fun aRightMarginTapIsNotTheNearestWord() {
        val wide = PageSpan(0, 4, 0.70f, 0.74f, 0.99f, 0.78f)
        assertNull(PageTap.wordStart(listOf(wide), 0.9625f, 0.766f))
        assertEquals(0, PageTap.wordStart(listOf(wide), 0.80f, 0.76f))
    }

    private fun word(text: String, words: List<PageSpan>, value: String): PageSpan =
        words.first { text.substring(it.start, it.end) == value }

    private fun loadPdf(): ByteArray {
        val loader = checkNotNull(javaClass.classLoader)
        val stream = loader.getResourceAsStream("alice-ch1-text.pdf")
            ?: error("alice-ch1-text.pdf is not on the test classpath")
        return stream.use { it.readBytes() }
    }
}
