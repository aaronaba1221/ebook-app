// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.tts.CandidateVoiceConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClauseSplitterTest {
    @Test fun shortSentenceIsUnchangedEvenWithAComma() {
        val text = "Hello, world."
        val clauses = ClauseSplitter.split(text)
        assertEquals(1, clauses.size)
        assertEquals(text, clauses.single().text)
        assertEquals(0, clauses.single().start)
        assertEquals(text.length, clauses.single().end)
    }

    @Test fun longSentenceWithCommasSplitsOnClausePunctuation() {
        val chunk = "one two three four five"
        val sentence = List(8) { chunk }.joinToString(", ")
        assertTrue(sentence.length > ClauseSplitter.MAX_CHARS)
        val clauses = ClauseSplitter.split(sentence)
        assertTrue(clauses.size > 1, "expected multiple clauses, got ${clauses.map { it.text }}")
        assertEquals(sentence, clauses.joinToString(" ") { it.text })
        for (clause in clauses) {
            assertEquals(clause.text, sentence.substring(clause.start, clause.end))
            assertTrue(clause.text.isNotEmpty())
        }
        for (clause in clauses.dropLast(1)) {
            val cut = sentence[clause.end - 1]
            assertTrue(cut == ',' || cut == ';' || cut == ':', "cut '$cut' before '${clause.text}'")
        }
        assertEquals(0, clauses.first().start)
        assertEquals(sentence.length, clauses.last().end)
    }

    @Test fun longSentenceWithoutPunctuationSplitsOnWordBoundaries() {
        val sentence = List(30) { "alpha" }.joinToString(" ")
        assertTrue(sentence.length > ClauseSplitter.MAX_CHARS)
        assertTrue(sentence.none { it == ',' || it == ';' || it == ':' })
        val clauses = ClauseSplitter.split(sentence)
        assertTrue(clauses.size > 1)
        assertEquals(sentence, clauses.joinToString(" ") { it.text })
        val budget = ClauseSplitter.maxClauseChars(
            CandidateVoiceConfig.DEFAULT_LENGTH_SCALE,
            speed = 1f,
            sentenceChars = sentence.length,
            phonemeCount = null,
        )
        for (clause in clauses) {
            assertEquals(clause.text, sentence.substring(clause.start, clause.end))
            assertTrue(clause.text.length <= budget || !clause.text.contains(' '))
            assertFalse(clause.text.first().isWhitespace())
            assertFalse(clause.text.last().isWhitespace())
        }
        for (clause in clauses.drop(1)) {
            assertTrue(sentence[clause.start - 1].isWhitespace())
        }
    }

    @Test fun phonemeHeavySentenceUnderTheCharacterCapStillSplits() {
        val text = "one two three four five six seven eight nine ten"
        assertTrue(text.length < ClauseSplitter.MAX_CHARS)
        val wholeMs = ClauseSplitter.phonemeAudioMs(400, CandidateVoiceConfig.DEFAULT_LENGTH_SCALE, 1f)
        assertTrue(wholeMs > ClauseSplitter.MAX_AUDIO_MS)
        val clauses = ClauseSplitter.split(text, phonemeCount = 400)
        assertTrue(clauses.size > 1, clauses.map { it.text }.toString())
        assertEquals(text, clauses.joinToString(" ") { it.text })
        for (clause in clauses.drop(1)) {
            assertTrue(text[clause.start - 1].isWhitespace())
        }
    }

    @Test fun timingsStitchBackToSentenceOffsets() {
        val sentence = "Hello, world this is longer"
        val first = ClauseSplitter.Clause("Hello,", 0, 6)
        val second = ClauseSplitter.Clause("world this is longer", 7, sentence.length)
        assertEquals(sentence.substring(first.start, first.end), first.text)
        assertEquals(sentence.substring(second.start, second.end), second.text)
        val parts = listOf(
            ClauseAudioStitcher.Part(first, ShortArray(100) { 1 }, listOf(1)),
            ClauseAudioStitcher.Part(second, ShortArray(300) { 2 }, listOf(1, 1, 1, 1)),
        )
        val stitched = ClauseAudioStitcher.stitch(sentence, parts, 22_050, "u")
        assertEquals(400, stitched.samples.size)
        assertEquals(100, stitched.samples.count { it.toInt() == 1 })
        val words = stitched.timing.words
        assertEquals(0, words.first().range.start)
        assertEquals(6, words.first().range.end)
        assertEquals(0L, words.first().startFrame)
        val world = words.first { it.range.start == 7 }
        assertEquals("world", sentence.substring(world.range.start, world.range.end))
        assertEquals(100L, world.startFrame)
        assertTrue(world.startFrame >= parts[0].samples.size)
        assertTrue(words.all { it.range.end <= sentence.length })
        assertEquals(400L, words.last().endFrame)
        assertEquals(stitched.timing.totalFrames, words.last().endFrame)

        val firstAlone = ClauseAudioStitcher.stitch(sentence, listOf(parts[0]), 22_050, "u")
        val secondAlone = ClauseAudioStitcher.stitch(sentence, listOf(parts[1]), 22_050, "u")
        assertEquals(words.first().startFrame, firstAlone.timing.words.first().startFrame)
        assertEquals(words.first().range, firstAlone.timing.words.first().range)
        val worldAlone = secondAlone.timing.words.first { it.range.start == 7 }
        assertEquals(0L, worldAlone.startFrame)
        assertEquals(world.startFrame, parts[0].samples.size + worldAlone.startFrame)
    }

    @Test fun splitClausesStitchOntoTheOriginalSentence() {
        val chunk = "red blue green yellow"
        val sentence = List(8) { chunk }.joinToString(", ")
        val clauses = ClauseSplitter.split(sentence)
        assertTrue(clauses.size >= 2)
        val parts = clauses.map { clause ->
            ClauseAudioStitcher.Part(clause, ShortArray(clause.text.length), emptyList())
        }
        val stitched = ClauseAudioStitcher.stitch(sentence, parts, 22_050, "utt")
        val second = clauses[1]
        val word = stitched.timing.words.first { it.range.start >= second.start }
        assertEquals(second.start, word.range.start)
        assertTrue(word.startFrame >= parts[0].samples.size.toLong())
        assertEquals(sentence, stitched.timing.text)
        assertTrue(stitched.timing.words.all { it.range.start >= 0 && it.range.end <= sentence.length })
        var frame = 0L
        for (timed in stitched.timing.words) {
            assertTrue(timed.startFrame >= frame || timed.startFrame == frame)
            frame = timed.endFrame
        }
        assertEquals(stitched.samples.size.toLong(), frame)
    }

    @Test fun firstClauseStopsAtACommaOrSixWords() {
        val comma = ClauseSplitter.splitLeading("Hello there, this sentence keeps going for a while after the comma.")
        assertTrue(comma.first().text.endsWith(","))
        assertTrue(comma.size >= 2)
        assertEquals(0, comma.first().start)
        val words = "one two three four five six seven eight nine"
        val lead = ClauseSplitter.splitLeading(words)
        assertEquals("one two three four five six", lead.first().text)
        assertTrue(lead[1].text.startsWith("seven"))
        assertTrue(lead.first().end <= lead[1].start)
    }
}
