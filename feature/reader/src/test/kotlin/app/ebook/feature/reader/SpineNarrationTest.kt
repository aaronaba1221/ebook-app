// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpineNarrationTest {
    @Test fun aSixMegabyteBookReachesTheLastChapterWithoutHoldingItAll() = runBlocking {
        val chapterChars = 250_000
        val count = 28
        val marker = "END-OF-BOOK"
        val chapters = iterator {
            repeat(count - 1) { index ->
                yield(NarrationChapter("c$index", "Chapter $index. ".padEnd(chapterChars, 'a')))
            }
            yield(NarrationChapter("last", marker.padEnd(chapterChars, 'z')))
        }
        val narration = SpineNarration(pull = {
            if (chapters.hasNext()) chapters.next() else null
        })
        var current = narration.start()
        var steps = 0
        while (current != null && !current.text.startsWith(marker)) {
            assertTrue(
                narration.retainedChars() <= chapterChars * (SpineNarration.LOOK_AHEAD + 1),
                "retained ${narration.retainedChars()} at step $steps",
            )
            current = narration.advance()
            steps++
            assertTrue(steps <= count, "narration did not reach the last chapter")
        }
        assertEquals(count - 1, steps)
        assertTrue(current?.text?.startsWith(marker) == true)
        assertTrue(chapterChars * count > 6_000_000)
    }

    @Test fun focusSkipsAheadAndDropsTheChaptersBeforeIt() = runBlocking {
        val chapters = (0 until 6).map { NarrationChapter("c$it", "text-$it") }.iterator()
        val narration = SpineNarration(pull = { if (chapters.hasNext()) chapters.next() else null })
        narration.start()
        val focused = narration.focus("c4")
        assertEquals("c4", focused?.id)
        assertTrue(narration.retainedChars() <= "text-4".length + "text-5".length)
        assertEquals("c5", narration.advance()?.id)
    }

    @Test fun focusMatchesTheFileNameWhenTheDirectoryDiffers() = runBlocking {
        val chapters = listOf(
            NarrationChapter("/OEBPS/contents.xhtml", "Contents of the book."),
            NarrationChapter("/OEBPS/chapter1.xhtml", "Chapter I starts here."),
        ).iterator()
        val narration = SpineNarration(pull = { if (chapters.hasNext()) chapters.next() else null })
        narration.start()
        val focused = narration.focus("chapter1.xhtml")
        assertEquals("chapter1.xhtml", ResourceRef.key(focused?.id.orEmpty()))
        assertTrue(focused?.text?.startsWith("Chapter I") == true)
    }

    @Test fun advanceSkipsABlankSeparatorAndReadsTheNextChapter() = runBlocking {
        val chapters = listOf(
            NarrationChapter("contents.xhtml", "Contents of the book."),
            NarrationChapter("blank.xhtml", "*******"),
            NarrationChapter("chapter1.xhtml", "Chapter I starts here."),
        ).iterator()
        val narration = SpineNarration(pull = { if (chapters.hasNext()) chapters.next() else null })
        narration.start()
        val next = narration.advanceSpeakable()
        assertEquals("chapter1.xhtml", next?.id)
    }
}
