// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.testlog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class TestJournalTest {
    @TempDir
    lateinit var temp: Path

    @Test fun offsetAndPageMismatchesAreMarked() {
        assertEquals(TestVerdict.OK, TestMatch.judge("start at offset 152", "started at offset 152"))
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("start at offset 152", "started at offset 0"))
        assertEquals(TestVerdict.OK, TestMatch.judge("page 2", "page 2"))
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("page 3", "page 2"))
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("start at offset 10", "timeout"))
        assertEquals(TestVerdict.OK, TestMatch.judge("offset 185", "offset=185"))
        assertEquals(TestVerdict.OK, TestMatch.judge("mark follows playhead offset 185", "offset=190 word=app"))
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("offset 185", "offset=900"))
        assertEquals(TestVerdict.MISMATCH, TestMatch.judge("start at offset 13365", "started at offset 14391"))
    }

    @Test fun theRingKeepsTheNewestEntriesAndReloads() {
        var now = 1_000L
        val journal = TestJournal(capacity = 3, clock = { now }, timeoutMs = 10_000)
        repeat(4) { index ->
            journal.event("tap", "word=w$index", "start at offset $index", "started at offset $index")
        }
        assertEquals(listOf(2L, 3L, 4L), journal.events().map { it.seq })
        journal.crash("main", IllegalStateException("boom"))
        val store = TestLogStore(temp.toFile(), journal)
        store.append(journal.events().last())
        store.appendCrash(journal.crashes().single())
        val restored = TestJournal(capacity = 3)
        TestLogStore(temp.toFile(), restored).load()
        assertEquals(4L, restored.events().single().seq)
        assertTrue(restored.crashes().single().trace.contains("IllegalStateException"))
    }

    @Test fun aPendingTapTimesOutAsAMismatch() {
        var now = 0L
        val journal = TestJournal(clock = { now }, timeoutMs = 1_000)
        journal.begin("tap", "word=third", "start at offset 12")
        now = 1_000
        journal.event("pause", "", "paused", "paused")
        val tap = journal.events().first()
        assertEquals(TestVerdict.MISMATCH, tap.verdict)
        assertEquals("timeout", tap.actual)
    }

    @Test fun theReportAndReplayStayFreeOfBookBodies() {
        val journal = TestJournal(clock = { 50L })
        journal.event("tap", "x=120 y=400 word=third", "start at offset 152", "started at offset 152")
        journal.event("arrow", "delta=1", "page 2", "page 1")
        journal.crash("main", IllegalStateException("queue"))
        val header = TestReportHeader(
            versionName = "0.2.0",
            versionCode = 184,
            commit = "fea6561",
            mappingId = "none",
            device = "Pixel 6",
            androidVersion = "14",
            tts = "device voice",
            book = "EPUB href=spine/0.xhtml offset=0 mode=SCROLL",
            settings = "highlight=pill layout=SCROLL session=abc",
        )
        val report = TestReport.format(header, journal.events(), journal.crashes(), note = "tap missed")
        assertTrue(report.startsWith("TEST LOG 1"))
        assertTrue(report.contains("MISMATCH"))
        assertTrue(report.contains("IllegalStateException"))
        assertFalse(report.contains("once upon"))
        val script = TestReplay.adbScript(TestReplay.parse(report))
        assertTrue(script.contains("adb shell input tap 120 400"))
        assertTrue(script.contains("adb shell input tap 964 1064"))
        File(temp.toFile(), "report.txt").writeText(report)
    }
}
