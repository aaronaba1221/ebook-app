// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import org.junit.jupiter.api.Assertions.assertTrue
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
    }
}
