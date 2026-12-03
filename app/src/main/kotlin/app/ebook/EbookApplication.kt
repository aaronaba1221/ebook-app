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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) recordLowMemoryExits(log)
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
    private fun recordLowMemoryExits(log: File) {
        val manager = getSystemService(ActivityManager::class.java) ?: return
        val notes = manager.getHistoricalProcessExitReasons(packageName, 0, 16).map { info ->
            ExitNote(
                timestampMs = info.timestamp,
                reason = info.reason.toString(),
                lowMemory = info.reason == android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
            )
        }
        val mark = File(filesDir, "crash-exits.txt")
        val seen = mark.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
        val next = CrashLog.recordExits(log, notes, seen)
        if (next != seen) mark.writeText(next.toString())
    }
}
