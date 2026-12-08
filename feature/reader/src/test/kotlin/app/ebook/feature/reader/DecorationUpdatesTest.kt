// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class DecorationUpdatesTest {
    @Test fun aHighlightThatShrinksToOneSpanIsClearedFirst() {
        assertEquals(
            listOf(DecorationUpdates.Step.CLEAR, DecorationUpdates.Step.APPLY),
            DecorationUpdates.steps(previousCount = 2, nextCount = 1),
        )
        assertEquals(listOf(DecorationUpdates.Step.APPLY), DecorationUpdates.steps(1, 1))
        assertEquals(listOf(DecorationUpdates.Step.APPLY), DecorationUpdates.steps(0, 1))
        assertEquals(listOf(DecorationUpdates.Step.APPLY), DecorationUpdates.steps(2, 0))
    }

    /**
     * Readium 3.4.0 does `target[position + i]` in `onChanged`. A merged change of width 2
     * against `listOf(oneSpan)` is `SingletonList.get(1)`.
     */
    @Test fun indexingTheNewListAtOneCrashesWhenItHoldsASingleDecoration() {
        val target = listOf("span-0")
        assertThrows(IndexOutOfBoundsException::class.java) {
            readiumOnChanged(target, position = 0, count = 2)
        }
        val submitted = submittedLists(previousCount = 2, next = target)
        assertEquals(emptyList<String>(), submitted[0])
        assertEquals(target, submitted[1])
        readiumOnChanged(submitted[1], position = 0, count = 1)
    }
}

/** The loop at DecorableNavigator.kt:220. */
private fun readiumOnChanged(target: List<String>, position: Int, count: Int) {
    for (i in 0 until count) {
        target[position + i]
    }
}

private fun submittedLists(previousCount: Int, next: List<String>): List<List<String>> =
    DecorationUpdates.steps(previousCount, next.size).map { step ->
        if (step == DecorationUpdates.Step.CLEAR) emptyList() else next
    }
