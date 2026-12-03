// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderNavTest {
    @Test fun aChevronMovesOnePageAndStopsAtTheEnds() {
        assertEquals(1, ReaderNav.step(0, 10, 1))
        assertEquals(1, ReaderNav.step(0, 10, 4))
        assertNull(ReaderNav.step(0, 10, -1))
        assertNull(ReaderNav.step(9, 10, 1))
        assertEquals(8, ReaderNav.step(9, 10, -3))
        assertFalse(ReaderNav.canPrevious(0))
        assertFalse(ReaderNav.canNext(9, 10))
        assertTrue(ReaderNav.canNext(0, 10))
    }

    @Test fun aChapterMovesOneViewportThenExactlyOneChapter() {
        val down = ReaderNav.turn(0, 3, scrollY = 0, viewport = 100, content = 250, delta = 1)
        assertEquals(ReaderNav.Place(0, 100, 100f / 150f), down)
        val edge = ReaderNav.turn(0, 3, scrollY = 150, viewport = 100, content = 250, delta = 1)
        assertEquals(ReaderNav.Place(1, 0, 0f), edge)
        val back = ReaderNav.turn(1, 3, scrollY = 0, viewport = 100, content = 200, delta = -1)
        assertEquals(ReaderNav.Place(0, ReaderNav.SCROLL_END, 1f), back)
        assertNull(ReaderNav.turn(0, 3, scrollY = 0, viewport = 100, content = 100, delta = -1))
        assertFalse(ReaderNav.canTurn(2, 3, scrollY = 0, viewport = 100, content = 100, delta = 1))
    }

    @Test fun aSwipeIsOneTurnAndASecondTapInsideTheGapIsIgnored() {
        assertEquals(1, ReaderNav.swipeDelta(-80f))
        assertEquals(-1, ReaderNav.swipeDelta(80f))
        assertNull(ReaderNav.swipeDelta(20f))
        assertTrue(ReaderNav.acceptTurn(nowMs = 1_000, lastMs = 0))
        assertFalse(ReaderNav.acceptTurn(nowMs = 1_100, lastMs = 1_000))
        assertEquals(400, ReaderNav.narrationOffset(textLength = 1_200, page = 1, pageCount = 3))
    }
}
