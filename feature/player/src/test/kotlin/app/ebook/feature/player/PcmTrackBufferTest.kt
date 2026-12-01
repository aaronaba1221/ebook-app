// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PcmTrackBufferTest {

    @Test fun pausedShortWriteDoesNotCountSamplesTheTrackRefused() {
        val buffer = PcmTrackBuffer()
        buffer.enqueue(ShortArray(10) { 7 })
        var calls = 0
        buffer.drain { _, _, _ ->
            calls += 1
            if (calls == 1) 2 else 0
        }
        assertEquals(2, buffer.committedFrames)
        assertTrue(buffer.hasUnwritten)
        assertEquals(8, buffer.copyPending().size)
        assertTrue(buffer.copyCommitted().all { it.toInt() == 7 })

        buffer.drain { _, _, count -> count }
        assertEquals(10, buffer.committedFrames)
        assertFalse(buffer.hasUnwritten)
    }

    @Test fun replaceDropsAudioThePreviousLoadHadNotCommitted() {
        val buffer = PcmTrackBuffer()
        buffer.enqueue(ShortArray(4) { 1 })
        buffer.drain { _, _, _ -> 0 }
        assertEquals(0, buffer.committedFrames)
        buffer.replace(ShortArray(3) { 2 })
        buffer.drain { _, _, count -> count }
        assertEquals(3, buffer.committedFrames)
        assertTrue(buffer.copyCommitted().all { it.toInt() == 2 })
        assertFalse(buffer.hasUnwritten)
    }
}
