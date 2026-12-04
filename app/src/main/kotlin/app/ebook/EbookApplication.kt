// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import androidx.annotation.RequiresApi
import app.ebook.core.formats.cache.MemoryTrim
import java.io.File

class EbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppMemory.appContext = applicationContext
        AppMemory.install(this)
        val log = File(filesDir, "crash.log")
        CrashLog.appVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        CrashLog.install(log)
        app.ebook.testlog.TestLog.install(File(filesDir, "test-log"))
        CrashLog.onRecorded = { thread, error -> app.ebook.testlog.TestLog.crash(thread, error) }
        app.ebook.testlog.MainThreadWatch().start()
        app.ebook.testlog.recordExitInfo(this, File(filesDir, "exit-watermark.txt"))
        app.ebook.qa.QaRuntime.install(File(filesDir, "qa"))
        val exits = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) lowMemoryExitTimes() else emptyList()
        val mark = File(filesDir, "crash-exits.txt")
        val seen = mark.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
        val fresh = exits.filter { it > seen }
        for (at in fresh) {
            CrashLog.note(log, "version=${CrashLog.appVersion} format=${CrashLog.bookFormat} exit=LOW_MEMORY at=$at")
        }
        if (fresh.isNotEmpty()) mark.writeText(fresh.max().toString())
        val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) latestExitReason() else "UNKNOWN"
        app.ebook.qa.QaRuntime.recover(reason)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppMemory.trim(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AppMemory.trim(MemoryTrim.COMPLETE)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun lowMemoryExitTimes(): List<Long> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val manager = getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(packageName, 0, 16)
            .filter { it.reason == android.app.ApplicationExitInfo.REASON_LOW_MEMORY }
            .map { it.timestamp }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun latestExitReason(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "UNKNOWN"
        val manager = getSystemService(ActivityManager::class.java) ?: return "UNKNOWN"
        val reason = manager.getHistoricalProcessExitReasons(packageName, 0, 1)
            .firstOrNull()?.reason ?: return "UNKNOWN"
        return exitReasonName(reason)
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private fun exitReasonName(reason: Int): String = when (reason) {
    android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
    android.app.ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
    android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
    android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH"
    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
    android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
    android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
    android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
    android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
    android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
    android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
    android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
    android.app.ApplicationExitInfo.REASON_OTHER -> "OTHER"
    14 -> "FREEZER"
    else -> "UNKNOWN"
}
