// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReadingPositionStoreTest {
    @TempDir lateinit var tmp: File

    @Test fun roundTripKeepsChapterAndScroll() {
        val store = ReadingPositionStore(tmp)
        store.write("book-1", ReadingPositionStore.Position(chapter = 2, scrollY = 480))
        assertEquals(ReadingPositionStore.Position(2, 480), store.read("book-1"))
        assertNull(store.read("missing"))
    }
}
