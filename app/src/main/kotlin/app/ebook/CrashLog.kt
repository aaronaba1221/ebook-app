// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Appends an uncaught exception to a rotating file in app-private storage. Does not send it anywhere. */
object CrashLog {
    const val MAX_BYTES = 1_048_576

    @Volatile var appVersion: String = ""
    @Volatile var bookFormat: String = ""
    var onRecorded: ((Thread, Throwable) -> Unit)? = null

    var file: File? = null
        private set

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

    fun record(file: File, thread: Thread, error: Throwable, version: String = appVersion, format: String = bookFormat) {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        note(file, "version=$version format=$format thread=${thread.name}\n$writer")
        app.ebook.qa.QaRuntime.noteCrash(error.message ?: error.javaClass.simpleName)
        runCatching { onRecorded?.invoke(thread, error) }
    }

    fun clear(file: File) {
        file.delete()
        File(file.parentFile, file.name + ".1").delete()
    }

    fun text(file: File): String {
        val previous = File(file.parentFile, file.name + ".1")
        val older = if (previous.isFile) previous.readText() else ""
        val current = if (file.isFile) file.readText() else ""
        return (older + current).ifBlank { "No crashes recorded." }
    }

    /**
     * Low-memory process exits seen at the next launch. [watermark] is the newest timestamp
     * already written, so a restart does not append the same kill again.
     * Returns the new watermark.
     */
    fun recordExits(file: File, exits: List<ExitNote>, watermark: Long): Long {
        var newest = watermark
        for (exit in exits.sortedBy { it.timestampMs }) {
            if (exit.timestampMs <= watermark || !exit.lowMemory) continue
            note(
                file,
                "version=$appVersion format=$bookFormat exit=${exit.reason} at=${exit.timestampMs}",
            )
            if (exit.timestampMs > newest) newest = exit.timestampMs
        }
        return newest
    }

    fun install(target: File) {
        file = target
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(target, thread, error)
            previous?.uncaughtException(thread, error)
        }
    }
}

data class ExitNote(val timestampMs: Long, val reason: String, val lowMemory: Boolean)
