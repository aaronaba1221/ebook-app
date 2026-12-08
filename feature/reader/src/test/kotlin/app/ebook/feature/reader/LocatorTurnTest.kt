// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocatorTurnTest {
    @Test fun aScrollTapIsNotATurnAndAnArrowIs() {
        assertFalse(LocatorTurns.isPageTurn(
            firstEvent = false,
            suppressed = true,
            userMoved = false,
            arrow = false,
            following = false,
            scroll = true,
        ))
        assertFalse(LocatorTurns.isPageTurn(
            firstEvent = false,
            suppressed = false,
            userMoved = false,
            arrow = false,
            following = false,
            scroll = true,
        ))
        assertTrue(LocatorTurns.isPageTurn(
            firstEvent = false,
            suppressed = false,
            userMoved = false,
            arrow = true,
            following = false,
            scroll = true,
        ))
        assertTrue(LocatorTurns.isPageTurn(
            firstEvent = false,
            suppressed = false,
            userMoved = false,
            arrow = false,
            following = false,
            scroll = false,
        ))
    }

    @Test fun aMissingFactoryDropsTheSavedNavigator() {
        assertFalse(ReadiumRestore.shouldRestore(factoryReady = false))
        assertTrue(ReadiumRestore.shouldRestore(factoryReady = true))
        assertEquals("android:support:fragments", ReadiumRestore.FRAGMENT_STATE)
    }

    @Test fun aPageDrawDoesNotWaitForever() {
        assertEquals(2, PageDraw.ATTEMPTS)
        assertTrue(PageDraw.ATTEMPT_MS in 5_000L..20_000L)
    }
}
