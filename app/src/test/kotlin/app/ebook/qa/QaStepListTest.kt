// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class QaStepListTest {
    @TempDir lateinit var tmp: File
    @Test
    fun oneStepPerLineAndTheReservedIds() {
        val steps = QaStepList.parse(
            """
            T00 Start the session

            A01 Open the library
            # ignored
            T98 Finalize after a crash
            T99 End and share
            """.trimIndent(),
        )
        assertEquals(listOf("T00", "A01", "T98", "T99"), steps.map { it.id })
        assertEquals("Open the library", steps[1].description)
        assertEquals(QaStepAction.START, QaStepList.action("T00"))
        assertEquals(QaStepAction.FINALIZE_CRASH, QaStepList.action("T98"))
        assertEquals(QaStepAction.END_AND_SHARE, QaStepList.action("T99"))
        assertEquals(QaStepAction.NONE, QaStepList.action("A01"))
    }

    @Test
    fun nextUnmarkedSkipsMarkedStepsAndWraps() {
        val steps = QaStepList.parse("A01 first\nA02 second\nA03 third")
        val marked = mutableSetOf("A01")
        assertEquals(1, QaStepList.nextUnmarked(steps, marked, 0))
        marked += "A02"
        assertEquals(2, QaStepList.nextUnmarked(steps, marked, 2))
        marked += "A03"
        assertEquals(2, QaStepList.nextUnmarked(steps, marked, 3))
    }

    @Test fun theStepListAndCursorSurviveANewStore() {
        val first = QaStepStore(tmp)
        first.save("A01 Open the library\nA02 Turn the page\n", 1)
        val next = QaStepStore(tmp).load()
        assertEquals("A01 Open the library\nA02 Turn the page\n", next?.text)
        assertEquals(1, next?.cursor)
    }
}
