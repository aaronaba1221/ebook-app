// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.testlog

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Main-thread stall detector. A missed post is an ANR breadcrumb, not a dialog. */
class MainThreadWatch(private val main: Handler = Handler(Looper.getMainLooper())) {
    private val answered = AtomicBoolean(true)
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        Thread({
            while (running) {
                answered.set(false)
                main.post { answered.set(true) }
                try {
                    Thread.sleep(5_000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                if (!answered.get()) {
                    TestLog.error("anr", "main thread did not run for 5s session=${TestLog.sessionId}")
                }
            }
        }, "ebook-anr-watch").apply { isDaemon = true }.start()
    }
}

fun recordExitInfo(app: Application, watermarkFile: File) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val manager = app.getSystemService(ActivityManager::class.java) ?: return
    val seen = watermarkFile.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
    var newest = seen
    val reasons = manager.getHistoricalProcessExitReasons(app.packageName, 0, 8)
    for (info in reasons) {
        if (info.timestamp <= seen) continue
        if (info.timestamp > newest) newest = info.timestamp
        val kind = when (info.reason) {
            android.app.ApplicationExitInfo.REASON_CRASH -> "crash"
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native-crash"
            android.app.ApplicationExitInfo.REASON_ANR -> "anr"
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "low-memory"
            else -> continue
        }
        val trace = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { info.traceInputStream?.bufferedReader()?.use { it.readText().take(2000) } }.getOrNull().orEmpty()
        } else {
            ""
        }
        TestLog.event("exit", kind, "clean exit", "$kind at ${info.timestamp} ${trace.replace('\n', ' ').take(180)}")
    }
    if (newest != seen) watermarkFile.writeText(newest.toString())
}
