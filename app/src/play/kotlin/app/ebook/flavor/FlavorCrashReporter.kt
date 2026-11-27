// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.flavor

import app.ebook.crash.CrashReporter
import app.ebook.crash.CrashReporting

/**
 * STUB for opt-in Firebase Crashlytics (play only). No Firebase dependency and no google-services.json yet: this
 * records nothing. Wiring it needs a Firebase project, the user's approval and a licence check (the GPLv3 section 7
 * draft does not cover Crashlytics).
 */
class FlavorCrashReporter : CrashReporter {
    private var optIn = false
    override val available: Boolean get() = CrashReporting.available
    override fun setUserOptIn(optIn: Boolean) { this.optIn = optIn && available }
    override fun record(t: Throwable) {
        if (!optIn) return
        // TODO(crashlytics): FirebaseCrashlytics.getInstance().recordException(t)
    }
}
