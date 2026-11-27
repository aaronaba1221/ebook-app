// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.flavor.FlavorCrashReporter
import app.ebook.notices.Notices
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayFlavorAppTest {
    @Test fun noticesListMlKit() {
        assertTrue(Notices.all.any { it.component.contains("ML Kit") })
        assertEquals("play", BuildConfig.FLAVOR)
    }

    @Test fun crashReportingIsOffByDefault() {
        // Built without -Pcrashlytics.enabled=true: the hook is unavailable, so opting in does nothing.
        assertFalse(BuildConfig.CRASH_REPORTING_AVAILABLE)
        assertFalse(FlavorCrashReporter().available)
    }
}
