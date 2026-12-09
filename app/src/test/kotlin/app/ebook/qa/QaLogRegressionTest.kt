// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class QaLogRegressionTest {
    @TempDir
    lateinit var temp: Path

    @Test fun theTestSessionLogStillRecordsSteps() {
        // WHY: the Test session is a product feature. The log, the step list, and the on-screen mark chip stay.
        val steps = QaStepList.parse("T00 Open the book\nA01 Tap a word\nT98 Note a crash\nT99 End and share\n")
        assertEquals(QaStepAction.START, QaStepList.action(steps.first().id))
        assertEquals(QaStepAction.FINALIZE_CRASH, QaStepList.action("T98"))
        assertEquals(QaStepAction.END_AND_SHARE, QaStepList.action("T99"))
        assertEquals(1, QaStepList.nextUnmarked(steps, setOf("T00"), 0))
        val log = QaSessionLog(temp.toFile())
        log.start(QaEnvironment("0.2.0", 1, "test", "jvm", "test", 1L, 0))
        log.event("book-open", mapOf("format" to "EPUB"))
        log.mark("A01", QaMark.PASS, "word tap")
        val files = checkNotNull(log.end())
        assertTrue(files.events.readText().contains("book-open"))
        assertTrue(files.events.readText().contains("A01"))
        assertTrue(log.summaryText().isNotBlank())
        val activity = source("src/main/kotlin/app/ebook/MainActivity.kt")
        val chip = source("src/main/kotlin/app/ebook/qa/QaMarkChip.kt")
        val screen = source("src/main/kotlin/app/ebook/qa/QaSessionScreen.kt")
        assertTrue(activity.contains("QaMarkChip"))
        assertTrue(activity.contains("QaSessionScreen"))
        assertTrue(activity.contains("QaRuntime"))
        assertTrue(chip.contains("fun QaMarkChip"))
        assertTrue(screen.contains("fun QaSessionScreen"))
    }

    private fun source(path: String): String {
        val file = listOf(File(path), File("app/$path")).firstOrNull { it.isFile }
            ?: error("missing $path from ${File(".").absoluteFile}")
        return file.readText()
    }
}
