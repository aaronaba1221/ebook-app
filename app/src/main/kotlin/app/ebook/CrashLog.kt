// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Appends an uncaught exception to a file in app-private storage. Does not send it anywhere. */
object CrashLog {
    fun record(file: File, thread: Thread, error: Throwable) {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        val line = "${System.currentTimeMillis()} ${thread.name} ${writer}\n"
        runCatching {
            file.parentFile?.mkdirs()
            file.appendText(line)
        }
    }

    fun install(file: File) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(file, thread, error)
            previous?.uncaughtException(thread, error)
        }
    }
}
