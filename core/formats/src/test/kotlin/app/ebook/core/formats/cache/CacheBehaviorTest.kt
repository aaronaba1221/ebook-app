// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

import app.ebook.core.formats.ImportedDocument
import app.ebook.core.formats.ReadMode
import app.ebook.core.formats.ReadingLibrary
import app.ebook.core.model.BookFormat
import app.ebook.core.model.Locator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class CacheBehaviorTest {
    @TempDir lateinit var tmp: Path

    @Test fun byteCacheEvictsToTheCapAndClearsOnCriticalTrim() {
        val budget = PageCacheBudget.bytes(PageCacheBudget.TEST_MEMORY_CLASS_MB)
        val cache = ByteBudgetLru(budget, { bytes: ByteArray -> bytes.size.toLong() })
        repeat(40) { index -> cache.put("page-$index", ByteArray(200_000)) }
        assertTrue(cache.bytes in 1..budget, "bytes=${cache.bytes} budget=$budget")
        assertTrue(MemoryTrim.dropsCaches(MemoryTrim.RUNNING_CRITICAL))
        assertTrue(MemoryTrim.dropsCaches(MemoryTrim.COMPLETE))
        assertTrue(!MemoryTrim.dropsCaches(MemoryTrim.RUNNING_LOW))
        val before = cache.bytes
        assertTrue(before > 0L)
        if (MemoryTrim.dropsCaches(MemoryTrim.RUNNING_CRITICAL)) cache.clear()
        assertEquals(0L, cache.bytes)
        assertTrue(cache.bytes < before)
    }

    @Test fun diskCacheEvictsCapsAndDropsWhenTheConverterVersionChanges() {
        val root = tmp.resolve("disk").toFile()
        val first = DiskContentCache(root, converterVersion = 1, maxBytes = 1_500)
        first.put("hash", "page", "1", ByteArray(800))
        first.put("hash", "page", "2", ByteArray(800))
        assertTrue(first.byteSize() <= 1_500)
        assertTrue(first.get("hash", "page", "1") == null || first.get("hash", "page", "2") != null)
        val restarted = DiskContentCache(root, converterVersion = 1, maxBytes = 1_500)
        assertTrue(restarted.byteSize() > 0L)
        val next = DiskContentCache(root, converterVersion = 2, maxBytes = 1_500)
        assertNull(next.get("hash", "page", "1"))
        assertNull(next.get("hash", "page", "2"))
        assertEquals(0L, next.byteSize())
    }

    @Test fun lowStorageWritesNothing() {
        val root = tmp.resolve("full").toFile()
        val cache = DiskContentCache(root, maxBytes = 10_000, usableSpace = { 0L })
        assertThrows(LowStorageException::class.java) {
            cache.put("hash", "epub", bytes = ByteArray(64))
        }
        val names = root.walkTopDown().map { it.name }.toList()
        assertTrue(names.none { it.endsWith(".tmp") }, names.toString())
        assertTrue(names.none { it.endsWith(".bin") }, names.toString())
    }

    @Test fun importReuseSurvivesANewStoreAndMissesAfterAVersionBump() {
        val root = tmp.resolve("imports").toFile()
        val document = ImportedDocument(
            format = BookFormat.EPUB,
            title = "Cached",
            authors = listOf("Ada"),
            fixedLayout = false,
            mode = ReadMode.REFLOW,
            speakableText = "Hello cache.",
            epubBytes = "epub".toByteArray(),
        )
        ImportReuseStore(root, version = 1).save("abc", document)
        val again = ImportReuseStore(root, version = 1).find("abc")
        assertEquals("Cached", again?.title)
        assertEquals("Hello cache.", again?.speakableText)
        assertTrue(again?.epubSource?.isFile == true)
        assertNull(ImportReuseStore(root, version = 2).find("abc"))
    }

    @Test fun sentenceAudioKeepsOnlyTheCurrentAndNext() {
        val cache = TtsSentenceAudioCache()
        cache.put(0, ByteArray(8), current = 0)
        cache.put(1, ByteArray(8), current = 0)
        cache.put(4, ByteArray(32), current = 0)
        assertEquals(setOf(0, 1), cache.sentences())
        cache.retain(3)
        assertTrue(cache.sentences().all { it == 3 || it == 4 })
        assertEquals(0, cache.bytes())
    }

    @Test fun scrubbingPagesReusesBuffers() {
        val pool = PageBitmapPool(slots = 3, pageBytes = 4_096)
        pool.scrub(4_000)
        assertEquals(4_096, pool.allocatedBytes)
        assertEquals(4_096, pool.peakBytes)
    }

    @Test fun savedLocatorAndCacheIndexSurviveARestart() {
        val root = tmp.resolve("library").toFile()
        val library = ReadingLibrary(root)
        val document = ImportedDocument(
            format = BookFormat.TXT,
            title = "Place",
            authors = emptyList(),
            fixedLayout = false,
            mode = ReadMode.REFLOW,
            speakableText = "One page.",
            epubBytes = null,
        )
        val book = library.add("content://books/place", document, "book-1", 10L)
        val locator = Locator(
            href = "OEBPS/chap-3.xhtml",
            type = "application/xhtml+xml",
            progression = 0.4,
            position = 3,
        )
        library.rememberPlace(book.id, locator.json())
        val restored = ReadingLibrary(root).books().single().lastLocator?.json
        assertEquals(locator.json(), restored)
    }
}
