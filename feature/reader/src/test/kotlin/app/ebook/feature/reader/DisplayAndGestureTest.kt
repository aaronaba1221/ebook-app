// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class DisplayAndGestureTest {
    @Test fun iteratorPiecesKeepDisplayOffsets() {
        val pieces = listOf("Hello ", "world.", " Next line")
        val assembled = DisplayText.assemble(pieces)
        assertEquals("Hello world. Next line", assembled.text)
        assertEquals(listOf(0 until 6, 6 until 12, 12 until 22), assembled.ranges)
        assertEquals(assembled.text.substring(assembled.ranges[1]), "world.")
    }

    @Test fun theClockPaintsASentenceTintAndALineBandOnThoseOffsets() {
        val text = "First line stays.\nSecond line moves."
        val assembled = DisplayText.assemble(listOf("First line stays.\n", "Second line moves."))
        assertEquals(text, assembled.text)
        val sentences = DisplayText.sentences(text)
        val plan = DecorationPlanner.plan(text, offset = 20, sentences = sentences, lineBand = true)
        val sentence = plan.single { it.kind == DecorationKind.SENTENCE }
        val line = plan.single { it.kind == DecorationKind.LINE }
        assertEquals("Second line moves.", text.substring(sentence.range))
        assertEquals("Second line moves.", text.substring(line.range))
        assertEquals(18, line.range.first)
    }

    @Test fun edgesTurnAndTheCentreDoesNotAndVolumeKeysDoNot() {
        assertEquals(ReaderGestures.Zone.PREVIOUS, ReaderGestures.zone(0.0f))
        assertEquals(ReaderGestures.Zone.PREVIOUS, ReaderGestures.zone(0.24f))
        assertEquals(ReaderGestures.Zone.CENTER, ReaderGestures.zone(0.25f))
        assertEquals(ReaderGestures.Zone.CENTER, ReaderGestures.zone(0.75f))
        assertEquals(ReaderGestures.Zone.NEXT, ReaderGestures.zone(0.76f))
        assertFalse(ReaderGestures.VOLUME_KEYS_TURN_PAGES)
        assertEquals(ReaderLayout.PAGED, ReaderLayout.entries.first())
    }
}
