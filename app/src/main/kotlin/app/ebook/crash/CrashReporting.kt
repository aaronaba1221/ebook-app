// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.crash

import app.ebook.BuildConfig

/** Opt-in crash reporting. Never on by default; the free flavor has no implementation at all. */
interface CrashReporter {
    val available: Boolean
    fun setUserOptIn(optIn: Boolean)
    fun record(t: Throwable)
}

object CrashReporting {
    val available: Boolean get() = BuildConfig.CRASH_REPORTING_AVAILABLE
}
