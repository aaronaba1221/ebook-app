// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.flavor.FlavorCrashReporter
import app.ebook.notices.LicenseTestAssets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FreeFlavorAppTest {
    @Test fun noticesDoNotClaimProprietaryOrPdfiumComponents() {
        val components = LicenseTestAssets.testNotices().joinToString("\n") { it.component }
        assertFalse(components.contains("ML Kit"))
        assertFalse(components.contains("Pdfium", ignoreCase = true))
        assertFalse(components.contains("GPLv3 section 7 additional permission"))
    }

    @Test fun ebookReaderNoticeStillShowsTheFullLicense() {
        val ebook = LicenseTestAssets.testNotices().single { it.component == "Ebook Reader" }
        assertTrue(ebook.text.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(ebook.text.contains("Additional permission under GNU GPL version 3 section 7"))
    }

    @Test fun noCrashReporting() {
        assertFalse(BuildConfig.CRASH_REPORTING_AVAILABLE)
        val r = FlavorCrashReporter()
        r.setUserOptIn(true)
        assertFalse(r.available)
        assertEquals("free", BuildConfig.FLAVOR)
    }
}
