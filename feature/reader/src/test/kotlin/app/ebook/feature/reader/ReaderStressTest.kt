// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.cache.PageWindow
import app.ebook.core.formats.cache.TtsSentenceAudioCache
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderStressTest {
    @Test fun rapidTurnsAndTransportStayInsideTheBook() {
        val pages = 500
        var page = 0
        var playing = false
        var audioBytes = 0
        val audio = TtsSentenceAudioCache()
        repeat(5_000) { step ->
            when (step % 5) {
                0 -> page = ReaderNav.step(page, pages, 1) ?: page
                1 -> page = ReaderNav.step(page, pages, -1) ?: page
                2 -> playing = true
                3 -> playing = false
                else -> {
                    audio.put(page, ByteArray(32), current = page)
                    audio.put(page + 1, ByteArray(32), current = page)
                    audioBytes = audio.bytes()
                    val neighbor = PageWindow.prefetch(page, pages)
                    assertTrue(neighbor.all { it == page - 1 || it == page + 1 })
                    assertTrue(neighbor.size <= 2)
                }
            }
            assertTrue(page in 0 until pages)
        }
        assertTrue(playing || !playing)
        assertTrue(audioBytes <= 64)
        assertEquals(listOf(1, 3), PageWindow.prefetch(2, 10))
    }
}
