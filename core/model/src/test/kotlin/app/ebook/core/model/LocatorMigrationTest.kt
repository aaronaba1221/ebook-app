// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocatorMigrationTest {
    private val legacy = LegacyReadingPosition(
        chapter = 2,
        scrollY = 480,
        charOffset = 120,
        sentenceIndex = 4,
        zoom = 2.5f,
    )
    private val chapter = "Hello world. ".repeat(20) + "The resume word sits here and then more text follows."

    @Test fun legacyPixelsBecomeAReflowLocatorAndRoundTrip() {
        val locator = LocatorMigration.fromLegacy(legacy, BookFormat.EPUB, maxScroll = 960, text = chapter)
        assertEquals("spine/2.xhtml", locator.href)
        assertEquals("application/xhtml+xml", locator.type)
        assertEquals(0.5, locator.progression)
        assertEquals(480, locator.scrollY())
        assertEquals(120, locator.charOffset())
        assertEquals(4, locator.sentenceIndex())
        assertEquals(2.5f, locator.zoom())
        assertTrue(locator.highlight?.isNotEmpty() == true)
        assertEquals(legacy, LocatorMigration.toLegacy(locator))
        val again = Locator.parse(locator.json())
        assertEquals(locator, again)
        assertEquals(locator.json(), again!!.json())
    }

    @Test fun anOlderTwoFieldRecordMigratesWithoutInventingASentence() {
        val decoded = LegacyReadingPosition.decode("3 90")
        val locator = LocatorMigration.fromLegacy(decoded!!, BookFormat.TXT)
        assertNull(locator.progression)
        assertEquals(LegacyReadingPosition(3, 90, 0, 0, 1f), LocatorMigration.toLegacy(locator))
    }

    @Test fun aFixedFormatBecomesAPageIndexAndInPageOffset() {
        val locator = LocatorMigration.fromLegacy(legacy, BookFormat.PDF)
        assertEquals("page/2", locator.href)
        assertEquals("application/pdf", locator.type)
        assertEquals(3, locator.position)
        assertEquals(2, locator.pageIndex())
        assertEquals(120, locator.inPageOffset())
        assertEquals(legacy, LocatorMigration.toLegacy(locator))
        assertEquals(locator, Locator.parse(locator.json()))
    }

    @Test fun aStoredRecordWinsAndAnEmptyStoreUsesTheBookLocator() {
        val book = Locator.reflow(href = "chapters/9.xhtml", progression = 0.2).json()
        val stored = legacy.encode()
        val fromPixels = LocatorMigration.resolve(stored, book, BookFormat.EPUB, maxScroll = 960)
        assertEquals("spine/2.xhtml", fromPixels?.href)
        assertEquals(480, fromPixels?.scrollY())
        val fromBook = LocatorMigration.resolve(null, book, BookFormat.EPUB)
        assertEquals("chapters/9.xhtml", fromBook?.href)
        assertEquals(0.2, fromBook?.progression)
        assertNull(LocatorMigration.resolve("not a place", "{", BookFormat.EPUB))
    }

    @Test fun bookLocatorJsonRoundTripsOnItsOwn() {
        val original = Locator.reflow(
            href = "OEBPS/chap-1.xhtml",
            progression = 0.25,
            title = "One",
            before = "Before ",
            highlight = "this phrase",
            after = " after",
        )
        val parsed = Locator.parse(original.json())
        assertEquals(original, parsed)
        val reading = ReadingLocator(original.json())
        assertEquals(original, Locator.parse(reading.json))
    }

    @Test fun readiumStyleJsonWithNullsAndSiblingExtrasParses() {
        val raw = """
            {"href":"c.xhtml","type":"application/xhtml+xml","title":null,
             "locations":{"fragments":["p"],"progression":0.25,"position":null,"scrollY":"10"},
             "text":{"before":"a","highlight":"b","after":null}}
        """.trimIndent()
        val locator = Locator.parse(raw)
        assertEquals("c.xhtml", locator?.href)
        assertEquals(0.25, locator?.progression)
        assertNull(locator?.position)
        assertEquals("10", locator?.extras?.get("scrollY"))
        assertEquals(listOf("p"), locator?.fragments)
        assertEquals("b", locator?.highlight)
        assertNull(locator?.after)
    }
}
