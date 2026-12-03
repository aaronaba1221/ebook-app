// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.app.Application
import app.ebook.core.formats.cache.MemoryTrim
import java.io.File

class EbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppMemory.appContext = applicationContext
        AppMemory.install(this)
        CrashLog.install(File(filesDir, "crash.log"))
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppMemory.trim(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AppMemory.trim(MemoryTrim.COMPLETE)
    }
}
