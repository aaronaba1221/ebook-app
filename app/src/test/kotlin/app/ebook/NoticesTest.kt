// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.notices.Notices
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NoticesTest {
    private val text = Notices.all.joinToString("\n") { it.component + " " + it.license + " " + it.text }

    @Test fun ijgAndLibpngAttributionsArePresent() {
        assertTrue(text.contains("based in part on the work of the Independent JPEG Group"))
        assertTrue(text.contains("PNG Reference Library Authors"))
    }

    @Test fun hifiTtsCcByAttributionIsPresent() {
        assertTrue(text.contains("en_US-hifi_tts_92-medium"))
        assertTrue(text.contains("CC BY 4.0"))
        assertTrue(text.contains("https://creativecommons.org/licenses/by/4.0/"))
    }
}
