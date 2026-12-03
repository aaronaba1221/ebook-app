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
        app.ebook.qa.QaRuntime.install(File(filesDir, "qa"))
        val exits = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) lowMemoryExitTimes() else emptyList()
        val mark = File(filesDir, "crash-exits.txt")
        val seen = mark.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
        val fresh = exits.filter { it > seen }
        for (at in fresh) {
            CrashLog.note(log, "version=${CrashLog.appVersion} format=${CrashLog.bookFormat} exit=LOW_MEMORY at=$at")
        }
        if (fresh.isNotEmpty()) mark.writeText(fresh.max().toString())
        app.ebook.qa.QaRuntime.recover(fresh)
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
}
