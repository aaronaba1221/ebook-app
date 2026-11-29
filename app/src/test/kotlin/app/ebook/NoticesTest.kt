// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.notices.LicenseAssets
import app.ebook.notices.Notices
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NoticesTest {
    private val licenseText = LicenseAssets.fromClasspathOrRepo()
    private val notices = Notices.all(licenseText)
    private val text = notices.joinToString("\n") { it.component + " " + it.license + " " + it.text }

    @Test fun ijgAndLibpngAttributionsArePresent() {
        assertTrue(text.contains("based in part on the work of the Independent JPEG Group"))
        assertTrue(text.contains("PNG Reference Library Authors"))
    }

    @Test fun hifiTtsCcByAttributionIsPresent() {
        assertTrue(text.contains("en_US-hifi_tts_92-medium"))
        assertTrue(text.contains("CC BY 4.0"))
        assertTrue(text.contains("https://creativecommons.org/licenses/by/4.0/"))
    }

    @Test fun voiceStackNoticesArePresent() {
        assertTrue(text.contains("espeak-ng-generated pronunciation lexicon"))
        assertTrue(text.contains("exception E1"))
        assertTrue(text.contains("sherpa-onnx 2.0.3"))
        assertTrue(text.contains("g2p_en"))
        assertTrue(text.contains("https://github.com/k2-fsa/sherpa-onnx"))
        assertTrue(text.contains("https://github.com/Kyubyong/g2p"))
    }

    @Test fun mlKitExceptionIsNoLongerMarkedDraft() {
        assertTrue(!text.contains("DRAFT, needs legal review"))
        assertTrue(text.contains("finalized as is by the copyright holder, 2026-11-29"))
    }

    @Test fun ebookReaderNoticeShowsTheFullPackagedLicense() {
        val ebook = notices.single { it.component == "Ebook Reader" }
        assertEquals(licenseText, ebook.text)
        assertTrue(ebook.text.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(ebook.text.contains("Additional permission under GNU GPL version 3 section 7"))
        assertTrue(ebook.text.contains("grant you additional permission to convey the resulting work."))
        // The short "See LICENSE." stub is no longer the whole notice text.
        assertTrue(ebook.text.length > 1000)
    }

    @Test fun section7PermissionExtractMatchesTheLicenseFile() {
        val extracted = LicenseAssets.section7Permission(licenseText)
        assertTrue(extracted.startsWith("Additional permission under GNU GPL version 3 section 7"))
        assertTrue(extracted.contains("grant you additional permission to convey the resulting work."))
        assertTrue(extracted.contains("You may remove this additional permission from your copy"))
        assertTrue(extracted.endsWith("\n"))
    }
}
