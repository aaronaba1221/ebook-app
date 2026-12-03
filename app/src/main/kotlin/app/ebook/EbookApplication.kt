// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.app.Application
import java.io.File

class EbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(File(filesDir, "crash.log"))
    }
}
