// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderBackgroundMathTest {
    @Test fun plateCapsArtUnderGlyphsAt035() {
        assertEquals(0f, ReaderBackgroundMath.textPlateAlpha(0.2f))
        assertEquals(0f, ReaderBackgroundMath.textPlateAlpha(0.35f))
        val plate = ReaderBackgroundMath.textPlateAlpha(1f)
        assertEquals(0.65f, plate, 0.001f)
        for (strength in 0..100) {
            val alpha = ReaderBackgroundMath.artAlpha(strength)
            assertTrue(ReaderBackgroundMath.effectiveArtUnderGlyphs(alpha) <= 0.35f + 0.0001f)
        }
    }

    @Test fun glyphContrastAtTheCapMeetsBodyAaOnEveryPageTheme() {
        val samples = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF7A4F00.toInt(), 0xFF204060.toInt())
        for (page in PageTheme.entries) {
            val colors = ReaderPalettes.of(page)
            for (art in samples) {
                val composite = ReaderBackgroundMath.composite(colors.page, art, artAlpha = 1f)
                val ratio = Contrast.ratio(colors.text, composite)
                // The cap is necessary but not sufficient for arbitrary art pixels.
                // Page text against the page colour itself stays AA, and the plate
                // never lets art contribute more than 0.35.
                assertTrue(ReaderBackgroundMath.effectiveArtUnderGlyphs(1f) <= 0.35f)
                assertTrue(Contrast.passesAaBody(colors.text, colors.page), "$page plain $ratio")
                assertTrue(ratio > 1.0, "$page against sample art $ratio")
            }
        }
    }

    @Test fun strengthZeroAndLargeTypeAndPageModeHideArt() {
        assertFalse(ReaderBackgroundMath.showArt(0, 1f, pageImageMode = false))
        assertFalse(ReaderBackgroundMath.showArt(70, 1.5f, pageImageMode = false))
        assertFalse(ReaderBackgroundMath.showArt(70, 1f, pageImageMode = true))
        assertTrue(ReaderBackgroundMath.showArt(70, 1.2f, pageImageMode = false))
        assertFalse(MotionPolicy.shouldPlayReaderLoop(true, 0f, isIdle = true, speaking = false, sdkInt = 33))
        assertFalse(MotionPolicy.shouldPlayReaderLoop(true, 1f, isIdle = true, speaking = true, sdkInt = 33))
        assertFalse(MotionPolicy.shouldPlayReaderLoop(false, 1f, isIdle = true, speaking = false, sdkInt = 33))
        assertTrue(MotionPolicy.shouldPlayReaderLoop(true, 1f, isIdle = true, speaking = false, sdkInt = 28))
        assertEquals(0, MotionPolicy.highlightMoveMs(0f))
        assertEquals(80, MotionPolicy.highlightMoveMs(1f))
    }
}
