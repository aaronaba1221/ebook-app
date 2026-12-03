// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.runBlocking
import app.ebook.core.model.BookFormat
import app.ebook.core.model.Locator
import app.ebook.core.model.LocatorMigration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReadingPositionStoreTest {
    @TempDir lateinit var tmp: File

    @Test fun roundTripKeepsChapterSentenceAndScroll() = runBlocking {
        val store = ReadingPositionStore(
            PreferenceDataStoreFactory.create(produceFile = { File(tmp, "pos.preferences_pb") }),
        )
        val saved = ReadingPositionStore.Position(chapter = 2, scrollY = 480, charOffset = 120, sentenceIndex = 4)
        store.write("book-1", saved)
        assertEquals(saved, store.read("book-1"))
        assertNull(store.read("missing"))
    }

    @Test fun zoomIsRememberedAndOlderRecordsStayAtFitWidth() {
        val zoomed = ReadingPositionStore.Position(1, 0, 0, 0, zoom = 2.5f)
        val decoded = ReadingPositionStore.decode(ReadingPositionStore.encode(zoomed))
        assertEquals(2.5f, decoded?.zoom)
        assertEquals(1f, ReadingPositionStore.decode("3 90")?.zoom)
        assertEquals(1f, ReadingPositionStore.decode("3 90 1 2")?.zoom)
    }

    @Test fun olderTwoFieldRecordsStillOpen() {
        val decoded = ReadingPositionStore.decode("3 90")
        assertEquals(ReadingPositionStore.Position(3, 90, 0, 0), decoded)
    }

    @Test fun aPixelRecordIsMigratedToALocatorAndTheBookLocatorFillsAnEmptyStore() = runBlocking {
        val store = ReadingPositionStore(
            PreferenceDataStoreFactory.create(produceFile = { File(tmp, "migrate.preferences_pb") }),
        )
        store.writeStored("book-1", "2 480 120 4 250")
        val bookLocator = Locator.reflow(href = "chapters/9.xhtml", progression = 0.2).json()
        val migrated = LocatorMigration.resolve(store.storedText("book-1"), bookLocator, BookFormat.EPUB, maxScroll = 960)
        assertEquals("spine/2.xhtml", migrated?.href)
        assertEquals(0.5, migrated?.progression)
        store.writeLocator("book-1", migrated!!)
        assertTrue(store.storedText("book-1")!!.trim().startsWith("{"))
        assertEquals(migrated, store.readLocator("book-1"))
        assertEquals(ReadingPositionStore.Position(2, 480, 120, 4, 2.5f), store.read("book-1"))

        val onlyBook = LocatorMigration.resolve(store.storedText("missing"), bookLocator, BookFormat.EPUB)
        assertEquals("chapters/9.xhtml", onlyBook?.href)
        assertEquals(onlyBook, Locator.parse(onlyBook!!.json()))
    }
}
