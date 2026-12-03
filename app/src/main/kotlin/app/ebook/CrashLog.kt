// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Appends an uncaught exception to a file in app-private storage. Does not send it anywhere. */
object CrashLog {
    const val MAX_BYTES = 1_048_576

    fun note(file: File, message: String) {
        runCatching {
            file.parentFile?.mkdirs()
            if (file.isFile && file.length() >= MAX_BYTES) {
                val previous = File(file.parentFile, file.name + ".1")
                previous.delete()
                if (!file.renameTo(previous)) {
                    file.writeText("")
                }
            }
            file.appendText("${System.currentTimeMillis()} $message\n")
        }
    }

    fun record(file: File, thread: Thread, error: Throwable) {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        note(file, "${thread.name} $writer")
    }

    fun install(file: File) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(file, thread, error)
            previous?.uncaughtException(thread, error)
        }
    }
}
