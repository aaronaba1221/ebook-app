// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class OnScreenLocatorRegressionTest {
    @Test fun theSavedOnScreenLocatorWinsForFb2AndXps() {
        // WHY: a fixed regression. Reopening an FB2 or XPS book uses the page that was on screen, not a leftover EPUB spine locator.
        val onScreen = Locator.reflow(href = "text/section2.xhtml", progression = 0.42)
            .withResume(880, 5, "x".repeat(2000))
        val staleEpub = Locator.reflow(href = "spine/0.xhtml", progression = 0.0)
            .withResume(0, 0)
        for (format in listOf(BookFormat.FB2, BookFormat.XPS)) {
            val chosen = LocatorMigration.resolve(onScreen.json(), staleEpub.json(), format)
            assertEquals(onScreen.href, chosen?.href, format.name)
            assertEquals(880, chosen?.charOffset(), format.name)
            assertEquals(5, chosen?.sentenceIndex(), format.name)
            assertNotEquals(staleEpub.href, chosen?.href, format.name)
            val fallback = LocatorMigration.resolve(stored = null, bookLocatorJson = onScreen.json(), format = format)
            assertEquals(onScreen.href, fallback?.href, format.name)
            assertEquals(880, fallback?.charOffset(), format.name)
        }
    }
}
