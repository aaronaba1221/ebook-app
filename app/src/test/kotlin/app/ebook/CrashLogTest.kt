// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CrashLogTest {
    @TempDir lateinit var tmp: File

    @Test fun recordWritesTheStackToALocalFileOnly() {
        val file = File(tmp, "crash.log")
        CrashLog.record(file, Thread.currentThread(), IllegalStateException("boom"))
        val text = file.readText()
        assertTrue(text.contains("boom"))
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("version="))
        assertTrue(text.contains("format="))
    }

    @Test fun lowMemoryExitsAreRecordedOnce() {
        val file = File(tmp, "crash.log")
        CrashLog.appVersion = "0.2.0"
        CrashLog.bookFormat = "PDF"
        val first = CrashLog.recordExits(
            file,
            listOf(
                ExitNote(10L, "3", lowMemory = true),
                ExitNote(20L, "1", lowMemory = false),
            ),
            watermark = 0L,
        )
        assertEquals(10L, first)
        val text = file.readText()
        assertTrue(text.contains("exit=3"))
        assertTrue(text.contains("version=0.2.0"))
        assertTrue(text.contains("format=PDF"))
        assertFalse(text.contains("exit=1"))
        val second = CrashLog.recordExits(
            file,
            listOf(ExitNote(10L, "3", lowMemory = true), ExitNote(30L, "3", lowMemory = true)),
            watermark = first,
        )
        assertEquals(30L, second)
        assertEquals(2, file.readText().lines().count { it.contains("exit=3") })
    }

    @Test fun clearDeletesTheLogAndTheRotatedCopy() {
        val file = File(tmp, "crash.log")
        CrashLog.note(file, "keep")
        File(tmp, "crash.log.1").writeText("old")
        CrashLog.clear(file)
        assertFalse(file.exists())
        assertFalse(File(tmp, "crash.log.1").exists())
        assertEquals("No crashes recorded.", CrashLog.text(file))
    }

    @Test fun noteRotatesAtOneMegabyte() {
        val file = File(tmp, "crash.log")
        file.writeBytes(ByteArray(CrashLog.MAX_BYTES) { 'a'.code.toByte() })
        CrashLog.note(file, "rotated")
        val previous = File(tmp, "crash.log.1")
        assertTrue(previous.isFile)
        assertTrue(previous.length() >= CrashLog.MAX_BYTES)
        assertTrue(file.readText().contains("rotated"))
        assertTrue(file.length() < CrashLog.MAX_BYTES)
        assertFalse(file.readText().startsWith("aaa"))
    }
}
