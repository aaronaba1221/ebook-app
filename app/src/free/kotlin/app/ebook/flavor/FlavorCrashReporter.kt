// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.flavor

import app.ebook.crash.CrashReporter

/** Free (F-Droid) flavor: no crash reporting, no network SDKs. */
class FlavorCrashReporter : CrashReporter {
    override val available = false
    override fun setUserOptIn(optIn: Boolean) = Unit
    override fun record(t: Throwable) = Unit
}
