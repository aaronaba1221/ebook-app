// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.flavor.FlavorCrashReporter
import app.ebook.flavor.FlavorNotices
import app.ebook.notices.LicenseAssets
import app.ebook.notices.LicenseTestAssets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayFlavorAppTest {
    @Test fun noticesListMlKit() {
        assertTrue(LicenseTestAssets.testNotices().any { it.component.contains("ML Kit") })
        assertEquals("play", BuildConfig.FLAVOR)
    }

    @Test fun noticesListExactSection7Permission() {
        val licenseText = LicenseTestAssets.license()
        val expected = LicenseAssets.section7Permission(licenseText)
        val notice = LicenseTestAssets.testNotices().single { it.component == FlavorNotices.SECTION_7_COMPONENT }
        assertEquals(expected, notice.text)
        assertEquals("Additional permission under GNU GPL version 3 section 7", notice.license)
        assertTrue(notice.text.contains("grant you additional permission to convey the resulting work."))
    }

    @Test fun pdfiumNoticeShowsPackagedApacheLicenceNotAStub() {
        val notice = LicenseTestAssets.testNotices().single { it.component == "PdfiumAndroid 2.0.3 and PDFium" }
        assertFalse(notice.text.contains("See the NOTICE file."))
        assertTrue(notice.text.contains("no META-INF/NOTICE"))
        assertTrue(notice.text.contains(LicenseTestAssets.packaged().apache20))
    }

    @Test fun crashReportingIsOffByDefault() {
        // Built without -Pcrashlytics.enabled=true: the hook is unavailable, so opting in does nothing.
        assertFalse(BuildConfig.CRASH_REPORTING_AVAILABLE)
        assertFalse(FlavorCrashReporter().available)
    }
}
