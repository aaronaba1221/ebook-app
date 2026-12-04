// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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

    @Test fun aTapDoesNotTurnThePageAndVolumeKeysDoNot() {
        assertFalse(ReaderGestures.TAP_TURNS_PAGE)
        assertFalse(ReaderGestures.VOLUME_KEYS_TURN_PAGES)
        assertEquals(ReaderLayout.PAGED, ReaderLayout.entries.first())
    }

    @Test fun aChapterSizedSpanPaintsOnlyTheCurrentWordAndLine() {
        val text = "First line stays.\nSecond line moves. Third stays too."
        val offset = text.indexOf("moves")
        val sentences = DisplayText.sentences(text)
        val plan = DecorationPlanner.plan(text, offset, sentences, lineBand = true, wordMark = true)
        val word = plan.single { it.kind == DecorationKind.WORD }
        val sentence = plan.single { it.kind == DecorationKind.SENTENCE }
        val line = plan.single { it.kind == DecorationKind.LINE }
        val wordText = text.substring(word.range)
        val sentenceText = text.substring(sentence.range)
        val lineText = text.substring(line.range)
        assertEquals("moves.", wordText)
        assertTrue(sentenceText.contains("moves."))
        assertTrue(lineText.contains("moves."))
        assertTrue(word.range.first >= sentence.range.first && word.range.last <= sentence.range.last)
        assertTrue(word.range.first >= line.range.first && word.range.last <= line.range.last)
        assertTrue(sentenceText.length < text.length)
        assertFalse(lineText.contains("\n"))
        val quote = DecorationPlanner.quote(text, 0 until text.length, word.range)
        assertEquals(wordText, quote?.highlight)
        assertTrue((quote?.highlight?.length ?: text.length) < text.length)
        assertFalse(quote?.highlight?.contains("First line") == true)
    }
}
