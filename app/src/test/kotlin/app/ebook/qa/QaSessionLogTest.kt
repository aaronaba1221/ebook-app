// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class QaSessionLogTest {
    @TempDir lateinit var tmp: File

    private fun env(at: Long = 1_000L) = QaEnvironment(
        versionName = "0.2.0",
        versionCode = 42,
        gitSha = "abc123def456",
        deviceModel = "TestPhone",
        androidVersion = "14",
        startedAtMs = at,
        memoryClassMb = 256,
    )

    @Test fun startEventsAndEndWriteCountsPeakHeapAndSlowestOpen() {
        val log = QaSessionLog(tmp, maxEventBytes = 10_000)
        log.start(env())
        log.event("open", mapOf("format" to "EPUB", "name" to "story.epub", "bytes" to "100", "firstPageMs" to "40"))
        log.event("open", mapOf("format" to "PDF", "name" to "scan.pdf", "bytes" to "9", "firstPageMs" to "900"))
        log.heap(1_000, 2_000, atMs = 2_000)
        log.heap(5_000, 100, atMs = 3_000)
        log.mark("B3", QaMark.PASS, "ok")
        log.mark("B4", QaMark.FAIL, "broke")
        log.mark("B5", QaMark.SKIP, "")
        log.event("crash", mapOf("message" to "boom"), atMs = 4_000)
        val files = checkNotNull(log.end(atMs = 5_000))
        val summary = files.summary.readText()
        assertTrue(summary.contains("PASS 1"))
        assertTrue(summary.contains("FAIL 1"))
        assertTrue(summary.contains("SKIP 1"))
        assertTrue(summary.contains("peak heap java=5000 native=2000"))
        assertTrue(summary.contains("crashes: 1"))
        assertTrue(summary.contains("scan.pdf 900 ms"))
        assertTrue(summary.contains("outcome: completed"))
        assertTrue(summary.contains("abc123def456"))
        assertTrue(summary.contains("TestPhone"))
        assertTrue(summary.contains("memory class: 256 MB"))
        val lines = files.events.readText().lines().filter { it.startsWith("{") }
        assertTrue(lines.first().contains("\"kind\":\"start\""))
        assertTrue(lines.any { it.contains("\"kind\":\"mark\"") && it.contains("B3") })
        assertFalse(log.isRunning())
    }

    @Test fun aRestartResumesAndACrashCanStillBeEnded() {
        val first = QaSessionLog(tmp)
        first.start(env())
        first.event("page-turn", mapOf("kind" to "SWIPE"))
        assertTrue(first.isRunning())
        val next = QaSessionLog(tmp)
        next.resume("LOW_MEMORY", atMs = 9_000)
        assertTrue(next.isRunning())
        val events = File(tmp, "qa-events.jsonl").readText()
        assertTrue(events.contains("process restarted"))
        assertTrue(events.contains("LOW_MEMORY"))
        assertFalse(next.summaryText().contains("ended abnormally"))
        next.noteCrash()
        assertTrue(next.crashPending())
        val ended = checkNotNull(next.endAbnormally(10_000))
        assertTrue(ended.summary.readText().contains("ended abnormally"))
        assertTrue(ended.summary.readText().contains("0.2.0"))
        assertFalse(next.isRunning())
        assertFalse(next.crashPending())
    }

    @Test fun theLatestMarkForAStepIsTheOneThatCounts() {
        val log = QaSessionLog(tmp)
        log.start(env())
        log.mark("A01", QaMark.PASS, "first")
        log.mark("A01", QaMark.FAIL, "second")
        log.mark("A02", QaMark.PASS, "")
        val files = checkNotNull(log.end())
        val summary = files.summary.readText()
        assertTrue(summary.contains("PASS 1"))
        assertTrue(summary.contains("FAIL 1"))
        assertTrue(summary.contains("SKIP 0"))
        val lines = files.events.readText().lines().filter { it.contains("\"kind\":\"mark\"") }
        assertEquals(3, lines.size)
        assertTrue(filesToShareContains(files))
    }

    private fun filesToShareContains(files: QaSessionFiles): Boolean {
        val log = QaSessionLog(tmp)
        val shared = log.filesToShare()
        return shared.any { it.name == "qa-events.jsonl" } && shared.any { it.name == files.summary.name }
    }

    @Test fun eventsRotateAndOnlyTheFileNameIsKept() {
        assertEquals("story.epub", QaSessionLog.fileName("/storage/Books/story.epub"))
        assertEquals("book", QaSessionLog.fileName("   "))
        val log = QaSessionLog(tmp, maxEventBytes = 500)
        log.start(env())
        repeat(40) { index ->
            log.event("page-turn", mapOf("kind" to "SWIPE", "name" to "page-$index.epub"))
        }
        assertTrue(File(tmp, "qa-events.jsonl.1").isFile)
        assertTrue(File(tmp, "qa-events.jsonl").length() < 2_000)
        val body = File(tmp, "qa-events.jsonl").readText() + File(tmp, "qa-events.jsonl.1").readText()
        assertFalse(body.contains("Once upon a time"))
        assertTrue(body.contains("page-"))
    }
}
